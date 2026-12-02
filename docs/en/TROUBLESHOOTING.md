# Troubleshooting

| Symptom | Where to check |
| --- | --- |
| The client connected without Bridge features | Use `/expertbridge`, check client version, server trust and the installation |
| A resource finished downloading and the effect has not started | Use `/expertbridge resources <player>`, compare the pack apply status and catalog readiness |
| An effect is missing for one player | Check viewer capability, audience membership, visibility and the selected profile |
| A player sees an object fall back to snapshots | Use `/expertbridge physics` and check for an unsupported module or an unavailable world query |
| A new backend keeps old visuals | Verify proxy/backend versions and session cleanup during the switch |
| There is no progress bar | Check ERP's `ui.showHud` and that the session is transferring or preparing Bridge resources |

Admin-only status commands use `expertbridge.admin.status`. Attach the relevant log interval and the exact client and server versions when reporting a problem. Keep secrets and private pack URLs out of logs you share.
