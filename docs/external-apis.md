# External API calls

Calls that the central backend makes to Microsoft To Do, Microsoft Planner and Jira Cloud.
Clients never call these APIs. Checked against the public documentation on 2026-12-30. Not run against real accounts yet.

Column "Doc": `checked` means that the path and the permission were read in the vendor documentation.
`to confirm` means standard behaviour that must be checked at the start of the lot.

## 1. Sign-in

### Microsoft (To Do, Planner)

| Step | Call | Notes |
|---|---|---|
| Consent | `GET https://login.microsoftonline.com/{tenant}/oauth2/v2.0/authorize` | Authorization code with PKCE. `{tenant}` is `consumers` for the personal instance, the company tenant for the professional one |
| Tokens | `POST https://login.microsoftonline.com/{tenant}/oauth2/v2.0/token` | `grant_type=authorization_code`, then `refresh_token` |

Scopes: `offline_access Tasks.Read`. With `access: approval`: `offline_access Tasks.ReadWrite`.

### Jira Cloud (OAuth 2.0, 3LO)

| Step | Call | Notes |
|---|---|---|
| Consent | `GET https://auth.atlassian.com/authorize` | `audience=api.atlassian.com`, `prompt=consent` |
| Tokens | `POST https://auth.atlassian.com/oauth/token` | The refresh token changes at each use: store the new one in the same transaction, under a row lock |
| Site | `GET https://api.atlassian.com/oauth/token/accessible-resources` | Gives the `cloudId` |

Base address of every later call: `https://api.atlassian.com/ex/jira/{cloudId}`.
Scopes: `offline_access read:jira-work`. With `access: approval`: add `write:jira-work`.

The return address of both flows is `https://{host}/v1/oauth/callback`. The user's browser opens it, so it works behind a VPN.

## 2. Reading

### Microsoft To Do (lot 2)

| Purpose | Call | Permission | Doc |
|---|---|---|---|
| Lists to choose from | `GET https://graph.microsoft.com/v1.0/me/todo/lists` | `Tasks.Read` | checked |
| Tasks of a list, every 5 min | `GET /v1.0/me/todo/lists/{listId}/tasks` | `Tasks.Read` | checked |
| One task | `GET /v1.0/me/todo/lists/{listId}/tasks/{taskId}` | `Tasks.Read` | path checked, permission to confirm |

Follow `@odata.nextLink` until the last page. The delta calls are not used: following the lists needs `Tasks.ReadWrite`.

### Microsoft Planner (lot 5, work accounts only)

| Purpose | Call | Permission | Doc |
|---|---|---|---|
| My tasks, every 15 min | `GET https://graph.microsoft.com/v1.0/me/planner/tasks` | `Tasks.Read` | checked |
| Name of a plan | `GET /v1.0/planner/plans/{planId}` | `Tasks.Read` | to confirm |
| Description, only if `hasDescription` and the task has changed | `GET /v1.0/planner/tasks/{id}/details` | `Tasks.Read` | path checked, permission to confirm |

The delta calls are not used: they exist only in `/beta`.

### Jira Cloud (lot 5)

| Purpose | Call | Scope | Doc |
|---|---|---|---|
| Changed issues, every 5 min | `POST /rest/api/3/search/jql` | `read:jira-work` | path checked, scope to confirm |
| Full read, once a day | same call, without the date | `read:jira-work` | same |
| An issue by its key (typed) or its `id` | `GET /rest/api/3/issue/{idOrKey}?fields=...` | `read:jira-work` | path checked, scope to confirm |

```json
{
  "jql": "(assignee = currentUser() AND statusCategory != Done) AND updated >= \"-15m\" ORDER BY updated ASC",
  "fields": ["summary", "description", "status", "duedate", "labels", "updated", "resolutiondate"],
  "maxResults": 100
}
```

- `15m` is the 5 min interval plus a 10 min overlap: the search index can be late. After a longer stop, the window is the time since the last success plus 10 min.
- An issue that is done or given to someone else leaves this result. The backend then reads it once by its `id`, to learn its last status.
- Follow `nextPageToken` until it is absent.

## 3. Mapping

| `external_task` | To Do | Planner | Jira |
|---|---|---|---|
| `external_id` | `id` | `id` | `id` |
| `external_key` | `id` | `id` | `key` |
| `url` | none | none | site address + `/browse/` + `key` |
| `title` | `title` | `title` | `fields.summary` |
| `status` | `status` | from `percentComplete` | `fields.status.name` |
| `status_group` = done | `completed` | `percentComplete` = 100 | status category `done` |
| `description` | `body.content` | `description` of the task details | `fields.description` |
| `start_at` | `startDateTime` | `startDateTime` | none: "Start date" is a custom field in Jira |
| `due_at` | `dueDateTime` | `dueDateTime` | `fields.duedate` |
| `closed_at` | `completedDateTime` | `completedDateTime` | `fields.resolutiondate` |
| `labels` | `categories` | `appliedCategories` | `fields.labels` |
| `external_version` | `@odata.etag` | `@odata.etag` | `fields.updated` |

- Descriptions come in three formats: text or HTML (To Do), text (Planner), Atlassian Document Format (Jira). All are converted to plain text, 10,000 characters at most. No HTML from a tool is ever displayed. The link opens the original.
- Readable keys: Jira only. For To Do and Planner the user pastes the link of the task: the form of these links, and whether they hold the `id`, is to confirm on a real account.
- `start_at` and `due_at` are read as days, not times. To confirm for Planner on a real account.
- By default the `id` of a To Do task changes when it moves to another list (vendor documentation). Ask for immutable identifiers with the header `Prefer: IdType="ImmutableId"`. To confirm on a real account.

None of the three has a general "cancelled" status. For Jira, `providers.jira.cancelledStatuses` in the instance configuration lists the status names that count as cancelled.

## 4. Writing (lot 5, only after an approval)

Read the task again first. If `external_version` differs from the one that was proposed, the change becomes `stale` and nothing is sent.

| Change | Call | Permission | Doc |
|---|---|---|---|
| Log time in Jira | `POST /rest/api/3/issue/{key}/worklog` with `started`, `timeSpentSeconds` | `write:jira-work` | path and fields checked |
| Create a Jira issue | `POST /rest/api/3/issue` | `write:jira-work` | checked |
| Title or due date in Jira | `PUT /rest/api/3/issue/{key}` | `write:jira-work` | path checked, scope to confirm |
| Status in Jira | `GET`, then `POST /rest/api/3/issue/{key}/transitions` | `read:` and `write:jira-work` | path checked, scope to confirm |
| Planner task | `PATCH /v1.0/planner/tasks/{id}` with `If-Match` | `Tasks.ReadWrite` | checked |
| To Do task | `PATCH /v1.0/me/todo/lists/{listId}/tasks/{taskId}` | `Tasks.ReadWrite` | to confirm |

Only Planner checks the version by itself (`If-Match`). For Jira and To Do, a change made between the second read and the write can be overwritten. The window is about one second.
Creating an issue or a worklog is not idempotent. If the answer is lost, the change becomes `failed` and the user decides. It is never sent again by itself.

## 5. Errors

| Answer | Action |
|---|---|
| 401 | Renew the token once. If it fails again, ask the user to sign in again |
| 403 | Stop this source and show the missing permission |
| 404 on one task | Mark it as missing |
| 429 | Wait for `Retry-After`, or back off exponentially |
| 5xx, timeout | Back off: 1, 2, 4, 8 min, then 15 min |

Limits per call: 5 s to connect, 20 s to read. Tokens and task titles are never written to the logs.
