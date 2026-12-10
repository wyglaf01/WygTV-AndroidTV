# WygTV online backup server

A small Cloudflare Worker on `wyglaf.com/wygtv-backup/*` that stores WygTV backups in Workers KV
(namespace `wygtv-backups`). WygTV encrypts each backup on the device with its backup code before
uploading, and stores it under the SHA-256 of the code, so the server never sees the code or the
playlist logins inside.

Deploy: push to `app` (or run the "Backup server" workflow by hand). It needs the repository secret
`CLOUDFLARE_API_TOKEN` (Cloudflare → My Profile → API Tokens → Create Token → "Edit Cloudflare Workers"
template, Account = yours, Zone = wyglaf.com). Optional `CLOUDFLARE_ACCOUNT_ID` if the token can see
more than one account.
