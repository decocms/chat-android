package cx.deco.android.core.chat

/**
 * deco.chat's OAuth 2.1 surface, as a native app of the person. Port of
 * chat-ios `App/Core/Chat/ChatOAuth.swift`; not implemented yet.
 *
 * What the port must keep (each one cost the iOS app a debugging round):
 * - scope `person offline_access`; refuse a token whose scope lacks `person`
 *   (it would post as an agent).
 * - dynamic registration (`POST /oauth/register`) per sign-in, PKCE S256,
 *   `GET /authorize`, `POST /oauth/token` (form-encoded, refresh tokens rotate).
 * - redirect is loopback `http://127.0.0.1:<port>/callback`: the server refuses
 *   custom schemes. `redirect_uri` must be byte-identical in all three calls.
 * - the HTTP client carries no cookies: a cookie makes the server treat the
 *   request as the web app and enforce a CSRF origin check.
 * - one refresh at a time; a token counts as fresh only with 60 s to spare.
 */
object ChatOAuth {
    const val ORIGIN = "https://chat.decocms.com"
    const val SCOPE = "person offline_access"
    const val CLIENT_NAME = "deco.chat Android"
}
