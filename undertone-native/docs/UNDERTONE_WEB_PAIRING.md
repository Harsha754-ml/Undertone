# Undertone web pairing plan

Status: design only. The current Desktop remote is a phone client for a separate desktop server; it is not a web login or a way to transfer the phone's account. No web companion or new pairing service is implemented by this document.

## Goal and boundary

The user opens a companion web app on a computer connected to the same private network as the phone. The page displays a short-lived QR code. In Undertone, the user scans it, sees the computer's name and the requested permissions, and explicitly approves or rejects it. Once approved, the phone shows the paired device, whether it is currently connected, its last activity and a disconnect action. Closing the browser or using another network must not silently grant access.

The web companion receives only functions and library data the user authorizes. Do not copy YouTube/Spotify cookies, passwords, or provider authentication tokens into the browser. Third-party accounts remain on the phone; web operations that need them must go through a narrowly scoped phone-side API or an independently authorized provider login. Decide which library data and controls are in the first release before implementing synchronization.

## Connection design

1. A small local companion process on the computer serves the browser on loopback and exposes a separate TLS endpoint on the private network for the phone. A normal static web page alone cannot accept arbitrary inbound connections from Android; local-only operation therefore requires a running companion process on the computer.
2. On each pairing attempt, the companion creates a random, one-use, short-lived ticket and displays a QR code containing the private-network endpoint, certificate fingerprint, ticket and protocol version. It must never contain provider credentials or a permanent session token.
3. The phone validates the QR format and private address, displays the device name, network endpoint, requested permissions and a short confirmation code, and asks for explicit approval. The phone connects using TLS with the QR fingerprint pinned and consumes the ticket once. Reject expired, reused, invalid or unexpected invitations.
4. After approval, issue a revocable, scoped device credential. Persist it in protected app storage and expose a separately protected session to the local browser. Scope requests to the exact approved device and operations. Check the browser origin, defend state-changing actions against CSRF and use secure, HttpOnly, SameSite cookies where browser transport supports them. A private Wi-Fi network is not a substitute for authentication or encryption.
5. Track active connections with heartbeats and expiry. The phone presents the current status, last seen time, approved permissions, and a disconnect/revoke control. Revocation invalidates credentials immediately and closes live connections. Local network discovery and background operation must respect Android version-specific permissions and lifecycle rules.
6. Synchronize approved library data in bounded pages with conflict handling. Treat media and third-party provider content according to its existing permissions; do not silently upload authentication material.

## Browser and deployment constraints

`localhost` is a potentially trustworthy browser origin, but a LAN IP address over plain HTTP is not equivalent. A certificate pinned by the Android app does not make that certificate trusted by a browser. Keep the browser-to-companion interface on loopback or provision a browser-trusted HTTPS origin; do not instruct users to bypass certificate warnings. Test the chosen setup across supported browsers, firewalls, VPNs and Wi-Fi isolation.

## Implementation sequence

1. Define the first approved data and command scopes and a versioned pairing/session API.
2. Implement the local companion process and browser UI, including expiring QR display and device identity.
3. Add a separate Android scan/approval flow and persistent device registry, rather than silently changing the meaning of the existing desktop remote.
4. Implement authorized data access, reconnect, expiry and revocation; add tests for ticket reuse, expiry, wrong certificate, unauthorized origin, offline/reconnect and disconnect.
5. Test on a phone and computer on the same network before enabling the feature in a public build. Add a desktop distribution only after the web companion works.
