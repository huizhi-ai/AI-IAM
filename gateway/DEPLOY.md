# Gateway ports

| Service | Default | Notes |
|---|---|---|
| APISIX HTTP Gateway | `4000` | Override via `APISIX_HTTP_PORT` |
| LiteLLM Proxy | `4001` | Override via `LITELLM_PORT` |
| APISIX Dashboard | `4002` | Enabled via `--profile dashboard`, override via `APISIX_DASHBOARD_PORT` |
| APISIX Admin API | `9180` | Localhost only (`127.0.0.1`), override via `APISIX_ADMIN_PORT` |

Change the dashboard password and `APISIX_ADMIN_KEY` before exposing any of these ports.
