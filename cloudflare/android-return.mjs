/** The native client starts OAuth with its own cookie and Accept: application/json.
 * If Android leaves the provider redirect in a browser, the browser has a different
 * session. Hand the result back to the app without modifying that browser session.
 */
export function androidReturn(request, url, vault) {
  const state = url.searchParams.get("state");
  if (
    request.method !== "GET" ||
    url.pathname !== "/auth/callback" ||
    !/^android_[A-Za-z0-9_-]{43}$/.test(state) ||
    !request.headers.get("accept")?.includes("text/html")
  )
    return null;

  const code = url.searchParams.get("code");
  const denied = url.searchParams.has("error") || !code || code.length > 2048;
  // The existing app forwards the opaque value using the session that started
  // authorization. Only that session can redeem it, once, within its OAuth window.
  const result = denied
    ? "error=access_denied"
    : "code=handoff." +
      vault.seal({
        type: "android-mal-return",
        state,
        code,
        expires: Date.now() + 600000,
      });
  const intent = `intent://animeshuffle.com/auth/callback?state=${state}&amp;${result}#Intent;scheme=https;package=com.animeshuffle.app;end`;
  return new Response(
    `<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Return to Anime Shuffle</title>
<style>
body{margin:0;background:#0a1622;color:#f4f7ff;font:16px/1.5 system-ui;display:grid;min-height:100svh;place-items:center}
main{max-width:24rem;padding:24px}h1{font-size:1.5rem}span{color:#8bdcf1}
a{display:block;text-align:center;background:#8bdcf1;color:#081722;padding:14px;border-radius:12px;font-weight:700;text-decoration:none}
small{display:block;color:#bbcede;margin-top:20px}
</style><main><h1>Anime <span>Shuffle</span></h1>
<p>${denied ? "MyAnimeList sign-in was canceled." : "Finish connecting MyAnimeList in the Android app where you started sign-in."}</p>
<a href="${intent}">Return to Anime Shuffle</a>
<small>If the app stays closed, enable Open supported links in Android settings for Anime Shuffle and start again from the app.</small></main></html>`,
    {
      headers: {
        "Content-Type": "text/html; charset=utf-8",
        "Cache-Control": "no-store",
        "X-Robots-Tag": "noindex, nofollow",
      },
    },
  );
}

export function authorizationCode(value, state, vault) {
  if (!value.startsWith("handoff.")) return value;
  const data = vault.open(value.slice("handoff.".length));
  if (
    data.type !== "android-mal-return" ||
    data.state !== state ||
    data.expires <= Date.now()
  )
    throw new Error("Invalid Android return");
  return data.code;
}
