# Security policy

## Reporting a vulnerability

Do not open a public issue. Report it privately through **Security → Report a vulnerability** on the GitHub repository page. Include the affected part, the steps to reproduce and the impact.

You will get an acknowledgement within 7 days.

## Supported versions

Only the latest commit on `main`, and the images built from it, receive fixes.

## How the repository is secured

| Control | Tool |
|---|---|
| Static analysis (code and workflows) | CodeQL, `.github/workflows/codeql.yml` |
| Vulnerable dependencies in pull requests | Dependency review, `.github/workflows/dependency-review.yml` |
| Known vulnerabilities in dependencies | `make audit`, part of `make ci` |
| Known vulnerabilities in the image | Grype, job `image` of `.github/workflows/ci.yml`: fails on a high finding that has a fix |
| Hardening of the containers and rights of the secrets | `make smoke`, same job |
| Backups | Readable by root only, checked by `make smoke`. Encrypted before they leave the NAS: `docs/operations.md` |
| Origin of the image | Signed provenance: `gh attestation verify oci://ghcr.io/alexbosch3000/task-tracker:sha-<commit> --owner alexbosch3000` |
| Dependency, action and image updates | Dependabot, `.github/dependabot.yml` |

- Actions are pinned to a full commit SHA, images to a digest.
- `GITHUB_TOKEN` is read-only by default. A write permission is granted per job, only where it is needed.

## Repository settings

These settings are not files. The owner sets them once in GitHub.

| Setting | Value |
|---|---|
| Settings → Code security | Dependency graph, Dependabot alerts and security updates, secret scanning, push protection and private vulnerability reporting enabled |
| Settings → Rules → `main` | Require a pull request, block force pushes, require the checks `ci`, `image`, `dependency-review` and `CodeQL` (exact names) |
| Packages → `task-tracker` → Visibility | Public, after the first publication: the NAS downloads the image without a login |
