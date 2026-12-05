# API

The Finance API is the only server part that phones and browsers reach. It listens on `127.0.0.1:8080` on the server computer, and phones reach it through the Tailscale HTTPS address. Request and response bodies are JSON, defined in `server/server/src/main/kotlin/com/venusta/server/Protocol.kt`.

## Who may call

| Caller | Proof | Where it comes from |
|---|---|---|
| Anyone who reaches the address | None | Health and sign-up routes only |
| Signed-in user | `Authorization: Bearer <access token>` | `POST /v1/auth/login` or `/v1/auth/register`. Access tokens last 15 minutes; `POST /v1/auth/refresh` gives a new pair |
| Server owner, from the computer | `X-Admin-Key` header with `server/.secrets/finance_admin_key` | `venusta.py dashboard` sends it; never give it to a phone |
| Server owner, in the dashboard | Owner session cookie | `POST /v1/dashboard/admin/redeem` with a one-use launch token, or `/v1/dashboard/admin/login` |

## Health

| Operation | Purpose |
|---|---|
| `GET /health/live` | The process is running |
| `GET /health/ready` | The API and database are ready; reports version, revision and schema, never financial data |

## Accounts and sessions

| Operation | Caller | Purpose |
|---|---|---|
| `GET /v1/auth/username-availability` | Anyone | Checks a username before sign-up |
| `POST /v1/auth/register` | Anyone with a one-use invitation code | Creates an account and signs this phone in |
| `POST /v1/auth/login` | Anyone | Signs a phone in with username and password |
| `POST /v1/auth/refresh` | Holder of a refresh token | Rotates the token pair |
| `POST /v1/auth/logout` | Signed-in user | Ends this phone's session |
| `GET /v1/me` | Signed-in user | The account's ID, username and name |
| `POST /v1/me/profile` | Signed-in user | Changes the display name |
| `DELETE /v1/me/account` | Signed-in user, with password and username | Moves the account to Trash for 90 days, or deletes it now |
| `POST /v1/registration-invites` | Signed-in user | Creates a one-use invitation for a new user |

## Sync and groups

| Operation | Caller | Purpose |
|---|---|---|
| `POST /v1/sync/push` | Signed-in user | Uploads queued changes; each batch applies in one transaction |
| `GET /v1/sync/pull` | Signed-in user | Downloads changes after a cursor, in order |
| `GET /v1/sync/bootstrap` | Signed-in user | Downloads every record the user may see, in pages |
| `POST /v1/groups/{groupId}/invites` | Group administrator | Creates a one-use invitation to that group only |
| `POST /v1/group-invites/accept` | Signed-in user | Joins the group of an invitation code |

## Server AI

| Operation | Caller | Purpose |
|---|---|---|
| `GET /v1/inference/status` | Signed-in user | Whether a model is ready; starts loading the selected model when it is not |
| `POST /v1/inference/sessions` | Signed-in user | Opens an assistant session |
| `POST /v1/inference/sessions/{sessionId}/cancel` | Session owner | Stops the running answer |
| `DELETE /v1/inference/sessions/{sessionId}` | Session owner | Closes the session |
| `POST /v1/responses` | Session owner | Sends a turn to the model and streams the answer |

Assistant turns pass through the API to the inference engine. They are not stored in PostgreSQL.

## Owner dashboard

| Operation | Caller | Purpose |
|---|---|---|
| `GET /dashboard` and its files | Anyone | The dashboard page; owner data needs the owner session |
| `GET /v1/dashboard/config` | Anyone | Server version and configured phone address |
| `GET /v1/dashboard/qr.svg` | Anyone | Draws a QR code for a given value |
| `POST /v1/dashboard/admin/launch` | Owner key | A one-use login token that lasts 60 seconds |
| `POST /v1/dashboard/admin/redeem` | Holder of a launch token | Starts an owner session |
| `POST /v1/dashboard/admin/login` | Owner key | Starts an owner session |
| `POST /v1/dashboard/admin/logout` | Owner session | Ends the owner session |
| `GET /v1/dashboard/admin/summary` | Owner session | Users, invitations, sessions |
| `POST /v1/dashboard/admin/registration-invites` | Owner session | Creates an enrollment invitation and QR for a private HTTPS address |
| `POST /v1/dashboard/admin/users/{username}/status` | Owner session | Disables or enables an account; disabling revokes its sessions |
| `DELETE /v1/dashboard/admin/users/{username}` | Owner session, with the username typed again | Deletes an account permanently |
| `GET /v1/dashboard/admin/inference` | Owner session | Models, downloads and engine state |
| `POST /v1/dashboard/admin/inference/settings` | Owner session | Saves inference settings |
| `POST /v1/dashboard/admin/inference/restore` | Owner session | Restores default inference settings |
| `POST /v1/dashboard/admin/inference/download` | Owner session | Downloads a model from the library |
| `POST /v1/dashboard/admin/inference/model-action` | Owner session | Selects, loads or unloads a model |
| `POST /v1/admin/registration-invites` | Owner key | Creates an invitation from the command line |

## Outside services

| Service | Used for | Notes |
|---|---|---|
| Tailscale | Private HTTPS between phones and the server | The owner's own Tailscale account; no public port |
| Model hosts, through the llama.cpp engine | Model downloads that the owner starts in the dashboard | Only on the owner's request; model licenses apply |
| llama.cpp server | Server AI inside the `venusta-inference` container | Reached only on the internal Docker network |

## Compatibility

- Android IDs and the sync header keep their values across app versions, so updates keep data and sessions.
