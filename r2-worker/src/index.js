// Heft Reng — ses yükleme Worker'ı (Cloudflare R2)
//
//  PUT    /sounds/{uid}/{id}.m4a|.wav   -> R2'ye yükler, {"url": "..."} döner (Android: m4a, web: wav)
//  DELETE /sounds/{uid}/{id}.m4a|.wav   -> siler
//  GET    aynı adres                    -> herkese açık, Range destekli
//  Tarayıcı (web sitesi) için CORS açıktır; yetki yine Firebase ID token ile kontrol edilir.
//
// Kimlik: "Authorization: Bearer <Firebase ID token>". Token imzası Google'ın açık anahtarlarıyla doğrulanır,
// path'teki {uid} token'daki kullanıcıyla aynı olmak zorundadır.
//
// Gerekli ayarlar (wrangler.toml veya panel):
//   R2 binding        : BUCKET
//   FIREBASE_PROJECT  : Firebase proje kimliği (ör. heftreng-xxxx)
//   PUBLIC_BASE       : R2 herkese açık adres (ör. https://pub-xxxx.r2.dev), sonunda / olmadan

const MAX_BYTES = 5 * 1024 * 1024;
const KEY_RE = /^sounds\/([A-Za-z0-9]{10,40})\/([A-Za-z0-9]{10,40})\.(m4a|wav)$/;
const JWKS_URL = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), { status, headers: { "content-type": "application/json" } });

function b64urlToBytes(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  const bin = atob(s);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}
const b64urlToJson = (s) => JSON.parse(new TextDecoder().decode(b64urlToBytes(s)));

async function verifyFirebaseToken(token, projectId) {
  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("bad token");
  const header = b64urlToJson(parts[0]);
  const payload = b64urlToJson(parts[1]);
  if (header.alg !== "RS256") throw new Error("bad alg");

  const jwksRes = await fetch(JWKS_URL, { cf: { cacheTtl: 3600, cacheEverything: true } });
  const jwks = await jwksRes.json();
  const jwk = jwks.keys.find((k) => k.kid === header.kid);
  if (!jwk) throw new Error("unknown kid");

  const key = await crypto.subtle.importKey(
    "jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", key, b64urlToBytes(parts[2]),
    new TextEncoder().encode(parts[0] + "." + parts[1]));
  if (!ok) throw new Error("bad signature");

  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== projectId) throw new Error("bad aud");
  if (payload.iss !== "https://securetoken.google.com/" + projectId) throw new Error("bad iss");
  if (!payload.exp || payload.exp < now) throw new Error("expired");
  if (!payload.sub) throw new Error("no sub");
  return payload.sub; // uid
}

async function handle(request, env) {
    const url = new URL(request.url);
    const key = decodeURIComponent(url.pathname.slice(1));
    const m = KEY_RE.exec(key);
    if (!m) return json({ error: "bad path" }, 404);
    // Herkese açık okuma: ses dosyasını Range desteğiyle akıt (r2.dev'e gerek yok)
    if (request.method === "GET" || request.method === "HEAD") {
      const obj = await env.BUCKET.get(key, { range: request.headers });
      if (!obj) return json({ error: "not found" }, 404);
      const headers = new Headers();
      obj.writeHttpMetadata(headers);
      headers.set("etag", obj.httpEtag);
      headers.set("accept-ranges", "bytes");
      headers.set("access-control-allow-origin", "*");
      let status = 200;
      if (obj.range) {
        const off = obj.range.offset ?? 0;
        const len = obj.range.length ?? obj.size - off;
        headers.set("content-range", "bytes " + off + "-" + (off + len - 1) + "/" + obj.size);
        headers.set("content-length", String(len));
        status = 206;
      } else {
        headers.set("content-length", String(obj.size));
      }
      return new Response(request.method === "HEAD" ? null : obj.body, { status, headers });
    }
    if (request.method !== "PUT" && request.method !== "DELETE") return json({ error: "method" }, 405);

    const auth = request.headers.get("authorization") || "";
    if (!auth.startsWith("Bearer ")) return json({ error: "no auth" }, 401);

    let uid;
    try {
      uid = await verifyFirebaseToken(auth.slice(7), env.FIREBASE_PROJECT);
    } catch (e) {
      return json({ error: "auth: " + e.message }, 401);
    }
    if (uid !== m[1]) return json({ error: "uid mismatch" }, 403);

    if (request.method === "DELETE") {
      await env.BUCKET.delete(key);
      return json({ ok: true });
    }

    const len = parseInt(request.headers.get("content-length") || "0", 10);
    if (!len || len > MAX_BYTES) return json({ error: "size" }, 413);
    const ct = request.headers.get("content-type") || "";
    if (!ct.startsWith("audio/")) return json({ error: "type" }, 415);

    await env.BUCKET.put(key, request.body, {
      httpMetadata: { contentType: m[3] === "wav" ? "audio/wav" : "audio/mp4", cacheControl: "public, max-age=31536000, immutable" },
    });
    return json({ url: env.PUBLIC_BASE.replace(/\/$/, "") + "/" + key });
}

const CORS = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET, HEAD, PUT, DELETE, OPTIONS",
  "access-control-allow-headers": "authorization, content-type, range",
  "access-control-expose-headers": "content-length, content-range, accept-ranges, etag",
  "access-control-max-age": "86400",
};

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
    const res = await handle(request, env);
    const out = new Response(res.body, res);           // başlıkları değiştirilebilir kopya
    for (const [k, v] of Object.entries(CORS)) out.headers.set(k, v);
    return out;
  },
};
