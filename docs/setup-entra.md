# Sign-in with Microsoft

Registers the application in Microsoft Entra, for the personal instance, then checks a real token. One action per step.
The reasons are in [decisions](decisions.md#decision-43-checks-of-a-token) 42 to 45.

| Item | Value |
|---|---|
| Registrations | One, for the API and all its clients |
| Accounts | Personal Microsoft accounts only |
| Client secret | None: a client cannot keep one |
| Scope | `api://<client id>/access_as_user` |

```mermaid
flowchart LR
  reg[Registration in Entra] --- id[Client id]
  id --- script[check-sign-in.mjs, on your PC]
  id --- env[File .env of the NAS]
  script -.-> sub[sub: your identifier for this registration]:::generated
  sub --- env
  classDef generated stroke-dasharray: 4 4
```

## Before you start

You need a Microsoft Entra directory. Since June 2024, Microsoft refuses a new registration outside of a directory, and a personal account alone has none
([Microsoft](https://learn.microsoft.com/en-us/entra/identity-platform/reference-breaking-changes)).

1. Sign in to <https://entra.microsoft.com> with your personal account.
2. Look under your account name, at the top right.

   Expected: the name of a directory. You have none if the portal shows the error `AADSTS16000` with the tenant `Microsoft Services`, or an identifier
   in place of the name. Then [create one](#create-a-directory) before step 3.

3. Set the portal to English: Settings, the gear at the top → Language + region. The labels below are those of the Microsoft documentation in English,
   read on 2027-01-01. The portal can differ.

### Create a directory

Only if you have none. The registration of an Azure account creates one. The Microsoft 365 Developer Program is not an alternative for a personal
account: it asks for a Visual Studio subscription or a partner company.

1. Open <https://azure.microsoft.com/free/>.
2. Choose the free account, not pay-as-you-go, and sign in with the same personal account.
3. Fill in the form.

   Expected: a telephone number and, in most cases, a payment card. Microsoft refuses virtual and prepaid cards. The bank can show a temporary hold.
   Nothing is charged during the trial unless you choose pay-as-you-go
   ([Microsoft](https://learn.microsoft.com/en-us/azure/cost-management-billing/troubleshoot-subscription/troubleshoot-azure-sign-up)).

4. Close every window of the portal, then sign in to <https://entra.microsoft.com> in a private window.

   Expected: the name of a directory, such as `Default Directory`, and no error `AADSTS16000`.

### Keep the directory

Without the directory, the registration is lost and the `sub` of each user changes.

| Fact | What to do |
|---|---|
| The Azure subscription is disabled after 30 days. [The directory remains](https://learn.microsoft.com/en-us/entra/fundamentals/how-subscriptions-associated-directory) | Nothing. Create no Azure resource |
| Microsoft does not say whether a registration can still be changed without an active subscription | Finish this page during the 30 days. If a later change is refused, pay-as-you-go without any resource is the way out |
| [An account without use nor sign-in for 12 months](https://learn.microsoft.com/en-us/azure/cost-management-billing/understand/keep-billing-accounts-active) is blocked after a notice, then deleted | Sign in to <https://entra.microsoft.com> at least twice a year, and read the emails of Microsoft |

## Register the application

1. Open Entra ID → App registrations → New registration.
2. Name: `task-tracker`. It is shown at the sign-in.
3. Supported account types: `Personal accounts only`.
4. Leave the redirect address empty.
5. Select Register.

   Expected: the page Overview of `task-tracker`.

6. Copy `Application (client) ID`.

   Expected: 36 characters, such as `11111111-1111-1111-1111-111111111111`. This is `<client id>` in the rest of this page.

Never delete this registration. A new one gives another `sub` to each user: the instance would no longer recognise them.

## Create the scope

1. Open Manage → Expose an API.
2. Beside `Application ID URI`, select Add.

   Expected: `api://<client id>` is proposed.

3. Select Save, without a change.
4. Select Add a scope.
5. Fill in the form.

   | Field | Value |
   |---|---|
   | Scope name | `access_as_user` |
   | Who can consent | `Admins and users` |
   | Admin consent display name | `Use the task tracker` |
   | Admin consent description | `Read and change the tasks and the time of the signed-in user` |
   | User consent display name | `Utiliser le suivi des tâches` |
   | User consent description | `Lire et modifier vos tâches et votre temps de travail` |
   | State | `Enabled` |

6. Select Add scope.

   Expected: one line, `api://<client id>/access_as_user`, enabled.

## Add the redirect address of the script

1. Open Manage → Authentication → Add Redirect URI.
2. Select `Mobile and desktop applications`. Not `Web`, which asks for a secret. Not `Single-page application`, which refuses a script.
3. Custom redirect URIs: `http://localhost`, without a port and without a final `/`. Microsoft ignores the port of this address.
4. Select Configure.

   Expected: `http://localhost` in the list, with the type `Mobile and desktop applications`.

Each real client gets its own redirect address in its own step, the PWA first (step 1.8).

## Check the registration

1. Open Manage → Certificates & secrets.

   Expected: no client secret and no certificate.

2. Open Manage → API permissions.

   Expected: `User.Read` of Microsoft Graph, or nothing. The portal adds it. Leave it: this application never requests it.

3. Open Manage → Manifest.

   Expected: `"signInAudience": "PersonalMicrosoftAccount"`, and `"requestedAccessTokenVersion": 2`. An older form of the manifest names the second one
   `accessTokenAcceptedVersion`.

## Check a real token

On your PC, with Node.js 22.13 or later, from the root of this repository.

1. Start the script.

   ```bash
   node scripts/check-sign-in.mjs <client id>
   ```

   Expected: `Open this address in your browser, and sign in: http://localhost:<port>`.

2. Open this address in the browser of the same PC.

   Expected: the sign-in page of Microsoft.

3. Sign in with your personal account.
4. Accept the permission `Utiliser le suivi des tâches`. Microsoft asks for it the first time only.

   Expected: the browser shows `Received. Close this page and go back to the terminal.`

5. Read the terminal.

   Expected:

   ```text
   iss   https://login.microsoftonline.com/9188040d-6c67-4c5b-b112-36a304b66dad/v2.0   as expected
   aud   <client id>   as expected
   scp   access_as_user   as expected
   ver   2.0   as expected
   sub   <your identifier>   personal: for .env only
   name  present
   ```

6. Keep the value of `sub` in your password manager. It is personal: never write it in this repository, an issue or a pull request.

The script never prints the token. Each person who uses the instance runs these steps with their own account: `sub` differs from one account to another.

With the address of an instance, the script also calls `GET /v1/me` and prints its status:

```bash
node scripts/check-sign-in.mjs <client id> https://<host name>
```

Expected: one more line, `GET /v1/me 200   as expected`, once the instance has the version of step 1.1 and the settings below.

## Settings of the instance

| Variable of `.env` | Value |
|---|---|
| `OIDC_ISSUER` | The value of `iss` |
| `OIDC_CLIENT_ID` | `<client id>` |
| `ADMIN_SUBJECTS` | Your `sub` |
| `USER_SUBJECTS` | Optional: the `sub` of the other persons, separated by commas |

## Problems

| Message | Cause | Fix |
|---|---|---|
| `AADSTS16000`, in the portal | Your account has no directory | [Create a directory](#create-a-directory) |
| `AADSTS50011`, or a page about `redirect_uri` | The redirect address is missing, or written in another way | [Add the redirect address](#add-the-redirect-address-of-the-script) |
| `AADSTS7000218` | The redirect address has the type `Web` | Remove it, then add it with the type `Mobile and desktop applications` |
| `AADSTS70011`, `invalid_scope` | The scope does not exist, or has another name | [Create the scope](#create-the-scope) |
| `AADSTS90009` | Microsoft refuses that an application requests a token for itself | Stop: assumption A8 of `decisions.md` is wrong, and the design has to change |
| `DIFFERENT` on a line | The token does not fit the design | Same |
| `the access token is not a signed JWT` | Same | Same |
