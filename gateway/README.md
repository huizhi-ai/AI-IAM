# Gateway

Optional APISIX + LiteLLM compose in front of IAM.

```bash
cd gateway
cp .env.example .env
docker compose up -d
```

Point the upstreams at your IAM process. Put real admin keys in `.env`, not in the compose file you publish.

See [DEPLOY.md](DEPLOY.md) for ports.
