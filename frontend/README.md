# LoginGuard frontend

From this directory, use the repository's locked Node version through mise.

```bash
mise exec -- npm ci
mise exec -- npm run dev
mise exec -- npm run verify
```

Use `npm run format` to apply Prettier and `npm test` for a single Vitest run. For type-aware rules, coverage reports, and Playwright setup, see [development tooling](../docs/development-tooling.md) and the [root README](../README.md#development).
