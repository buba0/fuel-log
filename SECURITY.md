# Security policy

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub: open the repository's **Security** tab and choose **Report a vulnerability**. Do not open a public issue.

Include the affected component (web app, API, desktop or iOS client), the version or commit, and the steps to reproduce. You should get a reply within a week. Fixes are released as soon as they are ready, and reporters are credited unless they prefer not to be.

## Supported versions

Only the latest commit on `main` and the latest desktop release receive security fixes.

## Deployment advice

- Serve the web app and API over HTTPS when they are reachable from outside a trusted network.
- Set `allow_signup` to `false` once your accounts exist.
- API tokens grant access to an account. Revoke unused tokens in **Preferences → API access**.
