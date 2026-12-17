# Releasing

Releases are built by the `Release` GitHub Actions workflow (`.github/workflows/release.yml`). It runs `maven-release-plugin` on a release branch, deploys the artifacts to GitHub Packages (`https://maven.pkg.github.com/stoerr/minichatgpt`), tags `vX.Y.Z`, and merges the release branch back into `develop` via PR.

Artifacts per release: `minichatgpt-server-X.Y.Z.jar`, `-exec.jar`, `.pom`, and `minichatgpt-server-X.Y.Z.zip` (the package described in [INSTALLATION.md](INSTALLATION.md) section A).

## Before releasing

- `develop` is green: latest `Maven tests`, CodeQL and GitGuardian checks pass.
- All intended PRs are merged into `develop`.
- `docs/` and `packaging/README.txt` describe the current behaviour.
- Current `develop` version is `X.Y.Z-SNAPSHOT` (`pom.xml`).
- Tag `vX.Y.Z` and branch `release/vX.Y.Z` do not exist on origin.

## Release process

1. Actions → **Release** → **Run workflow**. Branch: `develop` (the workflow refuses other branches).
2. `releaseVersion`: `X.Y.Z` (e.g. `0.2.0`).
3. `developmentVersion`: leave empty for patch+1 (`X.Y.(Z+1)-SNAPSHOT`), or set e.g. `0.3.0-SNAPSHOT`.
4. Wait for the run. Steps: validate → tag/branch check → `release:prepare` → push branch and tag → `release:perform` (deploy) → PR into `develop` → merge.
5. Verify (see below), then smoke test the package (RELEASING.md "Smoke test").
6. Manual UI test from the source checkout of `vX.Y.Z` (see "Manual UI test"), then the same test from the released package.

### Verify the upload

- Repository → **Packages** → `minichatgpt-server` shows version `X.Y.Z`.
- Or: `curl -sI -u "<github-user>:<token>" https://maven.pkg.github.com/stoerr/minichatgpt/net/stoerr/minichatgpt-server/X.Y.Z/minichatgpt-server-X.Y.Z.zip` returns `200` (`302` for redirects is also fine).
- The `Release` run log, step `release:perform`, lists `Uploaded to github: …` lines for `.pom`, `.jar`, `-exec.jar`, `.zip`.

## Exit codes

Each failure site in the workflow has its own exit code. The message before the exit is in the `::error::` line of the run log.

| Code | Meaning | Action |
|---|---|---|
| 10 | `releaseVersion` not `X.Y.Z` | Re-run with a valid version |
| 11 | `developmentVersion` not `X.Y.Z-SNAPSHOT` | Re-run with a valid version |
| 12 | Workflow not started on `develop` | Re-run from `develop` |
| 20 | Tag or `release/vX.Y.Z` already exists on origin | Pick another version, or delete the stale tag/branch after checking it (ask first) |
| 30 | `release:prepare` failed | Read the Maven output; no artifacts deployed. Fix and re-run |
| 31 | Push of release branch or tag failed | Check the log; the workflow deletes what it pushed |
| 32 | `release:perform` (deploy) failed | Usually credentials or network. Check the log for `status code` |
| 33 | PR creation or merge failed | Artifacts are deployed. Merge the PR manually (see below) |

On failures before the deploy (codes 10–31) the workflow removes the tag and release branch it pushed. After a successful deploy (`PERFORMED=1`) it never deletes them.

## After a successful deploy but a failed merge (exit 33)

The release PR (`release/vX.Y.Z` → `develop`) can be blocked because the required `Maven tests` check does not run on PRs created with `GITHUB_TOKEN`. Fix:

```bash
gh pr close <number> && gh pr reopen <number>
```

Once the check has passed, merge with `gh pr merge <number> --merge --delete-branch`.

## Known pitfalls

- `release:perform` needs `GITHUB_TOKEN` in its own `env:` block. Without it the Maven password is empty and the deploy returns `401`.
- Never run `release:perform` locally; the workflow is the only deploy path.
- Do not force-push `develop` or move tags.

## Smoke test

Run after each release. Pick the path you are testing.

### Package (`minichatgpt-server-X.Y.Z.zip`)

```bash
VERSION=X.Y.Z
curl -fL -u "<github-user>:<token>" -o /tmp/mcg-smoke/minichatgpt-server-$VERSION.zip \
  https://maven.pkg.github.com/stoerr/minichatgpt/net/stoerr/minichatgpt-server/$VERSION/minichatgpt-server-$VERSION.zip
unzip -q /tmp/mcg-smoke/minichatgpt-server-$VERSION.zip -d /tmp/mcg-smoke/app
cd /tmp/mcg-smoke/app
APP_TOKEN=test-token SYNC_TOKEN=sync-token OPENAI_API_KEY=dummy bin/start.sh start
curl -fsS http://127.0.0.1:3010/api/health                  # expect {"status":"ok"}
curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1:3010/   # expect 200
bin/start.sh status
bin/start.sh stop
```

Expected: health `{"status":"ok"}`, root `200`, status reports a PID, stop succeeds. Chat with a real key is optional.

### Source (tag `vX.Y.Z`)

```bash
git clone --branch vX.Y.Z <repository-url> /tmp/mcg-smoke/src
cd /tmp/mcg-smoke/src
mvn -q package
APP_TOKEN=test-token SYNC_TOKEN=sync-token OPENAI_API_KEY=dummy bin/start.sh start
curl -fsS http://127.0.0.1:3010/api/health                  # expect {"status":"ok"}
curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1:3010/   # expect 200
bin/start.sh stop
```

`bin/start.sh` runs the jar built by `mvn package` in the same directory. `OPENAI_API_KEY=dummy` lets the server start; a real key is needed only for chat.

Port 3010 must be free for either test. Stop the smoke instance before the next one.

## Manual UI test

Automated tests do not drive the browser, so this checklist is run by hand. Do it twice per release: once from the source checkout (`vX.Y.Z`, started with `bin/start.sh start` after `mvn package`), and once from the package (unzipped `minichatgpt-server-X.Y.Z.zip`, same start command). Use a real `OPENAI_API_KEY` for this test; the dummy key from the smoke test cannot chat.

Use a fresh data directory for each run so results are independent: stop the server, then delete the `data/` directory (or set `APP_DATA_PATH` to an empty directory) before starting again. Browser: `http://127.0.0.1:3010/`; when the app asks for the access token (alert prompt), enter the `APP_TOKEN` value.

Checklist (mark each `ok` / `FAIL: <what happened>`):

1. **Start**: the page loads with no error banner; the browser console shows no uncaught errors.
2. **Project**: click `New project` (`#newProjectBtn`), create `Release test`; it appears in the project list and is selected.
3. **Project settings**: open the project header, rename it to `Release test 2`, then back to `Release test`; the new name shows in the list.
4. **Conversation**: click `New conversation` (`#newConversationBtn`) and send `Reply with the word OK.`; an assistant reply appears and the conversation title is set (automatic title or a title change after `Regenerate title`).
5. **Persistence**: reload the page; the conversation and both messages are still there; selecting another conversation and back keeps the messages.
6. **Rename and favourite**: rename the conversation (`#renameBtn`) and mark it as favourite (`#favoriteConversationBtn`); both persist after reload.
7. **Advisors**: open the advisors bar on a conversation, run one advisor, and check that a result is shown.
8. **Canvas**: toggle the canvas (`#canvasToggle`), type a line, save (`#canvasSaveBtn`), reload; the text is still there.
9. **Search**: open search (`#searchBtn`), search for `OK`; the conversation is found and opens.
10. **Memories**: open memories (`#memoriesBtn`); the dialog opens and closes without error.
11. **Settings**: open settings (`#settingsBtn`); the dialog opens and closes without error.
12. **Export**: export the conversation (`#exportConversationBtn`); a JSON file is downloaded and is valid JSON.
13. **Delete**: delete the conversation (`#deleteBtn`), then the project (`#deleteProjectBtn`); both disappear and do not return after reload.
14. **Stop**: `bin/start.sh stop` ends the server; `bin/start.sh status` reports it stopped.

Pass criteria: all 14 `ok` in both runs. Record the source run and package run results in the release PR (or the GitHub release notes). Any `FAIL` blocks the release: fix on `develop`, then release a new patch version. Do not move the tag.

Note: the checklist is a manual check; keep it in sync with UI changes.
