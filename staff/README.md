# Staff workspace

[staff.mbf.tools](https://staff.mbf.tools) runs in its own Docker Compose stack at `/opt/stacks/mbf-staff` on mm-1. A separate Cloudflare tunnel routes only this hostname. The existing player site, logs Worker, chat Worker and Discord relay keep their own deployments.

The service checks the existing chat admin key against the chat Worker's conversations route. Enter a display name and the key at sign-in. The key stays in server memory for that session. The browser receives an HttpOnly session cookie that expires after four hours. Sign out when finished. Restarting the staff service also clears sessions.

The inbox and replies use the chat Worker. Case notes and resolved timestamps live in Deno KV for 30 days. A newer reply reopens the case. Flow links contain a random ID, carry no conversation credentials, and expire after 30 minutes. The player approves actions on their Quest. A screenshot request does not upload a file.

In the reply box, press Enter to send or Shift+Enter to start another line. Enter also sends a queued request without a message. Private notes keep their normal multiline behavior.

Select Edit next to a support reply to correct it. Delete hides either side's message from the player while keeping the text in staff history. The dashboard rejects stale revisions if another staff member changed the message first. Corrections to a person's Discord post appear separately in the thread.

The staff dashboard subscribes to `/api/events` after sign-in. A saved change triggers a refresh for the matching chat and inbox. The staff and player services exchange authenticated `POST /api/update` requests using separate HMAC keys derived from the Discord plan credential. If the Worker lacks Discord synchronization, the staff service includes the saved revision for the player gateway to relay. Session cookies and admin keys stay on the staff side.

## Checks

The dedicated MBF Tools Discord bot can issue a single diagnostic, screenshot or video review link through `POST /api/discord/plan`. This credential grants no access to the inbox or account sessions. The bot sends the link through the existing chat relay.

Keep `discord-plan.key` on mm-1 in the staff stack directory. UID 1000 needs read access with mode 0400. After rotating the chat revision key, regenerate the 64-character lowercase hex HMAC-SHA256 of `mbf-discord-plan-v1` using the trimmed ASCII contents of the chat stack's `revision.key` as the key. Recreate the staff container to reload the credential. Never copy the full Discord bridge key to the staff service.

Run `node --test staff/test.mjs` and `node --check staff/public/app.js` from the project root. The tests use a fake upstream, with no production posts. After deploying, check that `/health` returns 200 and an unauthenticated `/api/inbox` returns 401.

## Updating

Copy main.mjs, service.mjs, public, compose.yaml and tunnel.yml to the stack directory. Preserve the existing state directory and tunnel.json. The Deno process runs as UID 1000 and needs read access to public and write access to state. Only UID 65532 needs to read tunnel.json. Keep the tunnel credential and database outside source control.

Run `docker compose up -d --force-recreate staff` to load the changed files. Restart the tunnel only when its configuration changes. The staff service fetches the Quest 1.40.8 feed when a signed-in staff member opens the mod selector. It caches the list for 15 minutes and keeps the last good list in memory during outages. To disable or remove a mod missing from the feed, enter its exact installed ID from the diagnostic. The headset checks that the mod is installed, protects core mods and asks for approval. Adding or enabling mods still requires a catalog entry. A plan contains mod IDs only. The headset checks each selected download independently.
