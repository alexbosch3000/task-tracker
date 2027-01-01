#!/usr/bin/env node
// Signs in with a real account and prints what the access token holds, never the token itself. How to use it: docs/setup-entra.md.
//   node scripts/check-sign-in.mjs <client id> [address of an instance]
// With an address, it also calls GET /v1/me with the token. Same flow as the clients: authorization code with PKCE, no secret.
// AUTHORITY replaces the personal Microsoft accounts by another identity provider, for example the one of a company.
import { createHash, randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';

const SCOPE = 'access_as_user';
const authority = process.env.AUTHORITY || 'https://login.microsoftonline.com/consumers/v2.0';
const [clientId, instance] = process.argv.slice(2);

function stop(message) {
  console.error(`check-sign-in: ${message}`);
  process.exit(1);
}

/** The token only leaves in HTTPS, or stays on this machine. */
function isSafe(address) {
  const url = URL.canParse(address) ? new URL(address) : {};
  return url.protocol === 'https:' || (url.protocol === 'http:' && ['localhost', '127.0.0.1'].includes(url.hostname));
}

/** Status and JSON body. The body is never printed: that of the identity provider can hold the token. */
async function call(what, url, options) {
  const response = await fetch(url, { redirect: 'manual', signal: AbortSignal.timeout(20_000), ...options })
    .catch((e) => stop(`${what} cannot be reached (${e.cause?.code ?? e.name})`));
  return { status: response.status, body: await response.json().catch(() => ({})) };
}

/** First line of the explanation of the identity provider. The next ones are identifiers and a date. */
const reason = (answer) => `${answer.error ?? 'no reason given'}. ${(answer.error_description ?? '').split(/[\r\n]/)[0]}`;

/** Waits for the browser to come back from the identity provider, and gives the parameters that it brings. */
async function signIn(authorizationEndpoint, parameters) {
  const server = createServer().listen(0, '127.0.0.1');
  await once(server, 'listening');
  const redirectUri = `http://localhost:${server.address().port}`;
  const start = new URL(authorizationEndpoint);
  start.search = new URLSearchParams({ ...parameters, redirect_uri: redirectUri });
  console.log(`Open this address in your browser, and sign in: ${redirectUri}`);

  const answer = await new Promise((resolve) => {
    server.on('request', (request, response) => {
      const { pathname, searchParams } = new URL(redirectUri + request.url);
      if (pathname !== '/') {
        response.writeHead(404).end();
      } else if (!searchParams.has('state')) {
        response.writeHead(302, { location: start.href }).end();
      } else if (searchParams.get('state') !== parameters.state) {
        response.writeHead(400).end('This answer belongs to another sign-in.');
      } else {
        response.writeHead(200, { 'content-type': 'text/plain', connection: 'close' })
          .end('Received. Close this page and go back to the terminal.', () => resolve(Object.fromEntries(searchParams)));
      }
    });
  });
  server.close();
  server.closeAllConnections();
  return { ...answer, redirectUri };
}

if (!/^[\da-f]{8}(-[\da-f]{4}){3}-[\da-f]{12}$/i.test(clientId ?? '')) {
  stop('usage: node scripts/check-sign-in.mjs <client id> [address of an instance]');
}
if (!isSafe(authority) || (instance && !isSafe(instance))) {
  stop('an address must start with https://, except on this machine');
}

const discovery = await call('the identity provider', `${authority}/.well-known/openid-configuration`);
if (!discovery.body.token_endpoint) {
  stop(`no discovery document at ${authority} (status ${discovery.status})`);
}

const scope = `openid profile api://${clientId}/${SCOPE}`;
const verifier = randomBytes(32).toString('base64url');
const answer = await signIn(discovery.body.authorization_endpoint, {
  client_id: clientId,
  response_type: 'code',
  scope,
  state: randomBytes(16).toString('base64url'),
  code_challenge: createHash('sha256').update(verifier).digest('base64url'),
  code_challenge_method: 'S256',
  prompt: 'select_account',
});
if (!answer.code) {
  stop(`sign-in refused: ${reason(answer)}`);
}

const { status, body } = await call('the identity provider', discovery.body.token_endpoint, {
  method: 'POST',
  body: new URLSearchParams({
    grant_type: 'authorization_code', client_id: clientId, scope, code: answer.code, code_verifier: verifier, redirect_uri: answer.redirectUri,
  }),
});
const token = body.access_token;
if (!token) {
  stop(`no access token (status ${status}): ${reason(body)}`);
}
if (!/^[\w-]+\.[\w-]+\.[\w-]+$/.test(token)) {
  stop('the access token is not a signed JWT: the API could not check it');
}

const claims = JSON.parse(Buffer.from(token.split('.')[1], 'base64url'));
let correct = true;
function show(name, value, expected, accepted = value === expected) {
  correct &&= accepted;
  console.log(`${name.padEnd(5)} ${value ?? 'absent'}   ${accepted ? 'as expected' : `DIFFERENT, expected ${expected}`}`);
}
show('iss', claims.iss, discovery.body.issuer);
show('aud', claims.aud, clientId);
show('scp', claims.scp, SCOPE, String(claims.scp).split(' ').includes(SCOPE));
show('ver', claims.ver, '2.0');
console.log(`sub   ${claims.sub ?? 'absent'}   personal: for .env only`);
console.log(`name  ${claims.name ? 'present' : 'absent'}`);

if (instance) {
  const me = await call('the instance', new URL('/v1/me', instance), { headers: { authorization: `Bearer ${token}` } });
  show('GET /v1/me', me.status, 200);
}
process.exitCode = correct ? 0 : 1;
