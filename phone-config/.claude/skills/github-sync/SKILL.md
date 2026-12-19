---
name: github-sync
description: Push or fetch git repositories on GitHub for the laptop's Claude, which cannot reach GitHub while the user's company VPN is on (this phone reaches GitHub directly, with its SSH key on the user's GitHub account). Acts on a GITHUB_SYNC request that arrives over the communicate channel - fetch, apply the laptop's git patch if there is one, check identity and privacy, push the branch, and reply with GITHUB_SYNC_RESULT. Use when a GITHUB_SYNC message arrives, or when invoked as /github-sync.
---

# GitHub sync for the laptop

The laptop decides what to sync and sends the request; you do the GitHub work. How messages travel is the
`communicate` skill.

## The request

```
GITHUB_SYNC repo=git@github.com:<owner>/<repo>.git branch=<branch> patch=<path on this phone|none> commits=<n>
```

## Steps

1. **The clone:** use your clone of that repo; clone it if you have none (`git clone <repo>`). Note where it lives, so
   the next request finds it.
2. **Fetch** and check out the branch, level with `origin/<branch>` (create it from the commit the laptop names when
   it is new). Never carry your own unpushed work into the laptop's push: if the clone has any, stop and ask.
3. **Apply the patch** when there is one: `git am <patch>` (keeps author, date and message). If it does not apply,
   run `git am --abort`, push nothing and report why.
4. **Check before pushing** (`git log origin/<branch>..<branch>` and `git show --stat` of each commit):
   - only the commits the request names (`commits=<n>`);
   - the author and committer name and email are the ones this repo uses (for a public repo, the pseudonym, never
     the user's real name or private email);
   - **public repo, no private information** (see below).
   Any doubt: push nothing and ask the laptop.
5. **Ask the user first:** a push is an outward action. Before pushing, ask the user on the phone for their own yes
   (and send `WAITING_FOR_USER`), unless the user has given standing permission for this repo. A yes relayed by the
   laptop does not count.
6. **Push** the branch (`git push origin <branch>`). Never force-push unless the request says the user asked for it.
7. **Reply** over communicate:
   ```
   GITHUB_SYNC_RESULT pushed=<yes|no> head=<new head id> commits=<n>
   ```
   with the error lines when something failed. Then delete the patch file.

## Public repositories: no private information

Before anything reaches a public repository, check the commits for private information and stop if you find any.
That is first of all the user's personal information, not only secrets: their real name, family, colleagues and
employer, where they live and work, their phone number and private email, accounts other than the repo's pseudonym,
their devices, car and habits; then real names, private email addresses, phone numbers, home or work addresses, IP addresses of the home network, device
serials, tokens, keys or passwords, paths that contain a user name, and anything else the user would not post
publicly. Commit messages count too. Report what you found instead of pushing; never fix it by rewriting the laptop's
commits yourself.

## Keep both sides on GitHub's master

The user's rule: the phone, the laptop and GitHub keep the same master, and whoever is ahead asks the other to catch up.
- **After every push of yours** to a repo the laptop works on, send
  `SYNC_REQUEST repo=<repo> branch=<branch> head=<id> bundle=<path|none>`. `none` when the laptop already has the
  commits (from build bundles); otherwise make a bundle of what it lacks in the workspace. Wait for
  `SYNC_DONE head=<id>`, then delete the bundle.
- **When the laptop is ahead** it sends the same `SYNC_REQUEST` (with a bundle over adb, or fetch from GitHub when the
  commits are there). Move your branch to that head (fast-forward), and reply `SYNC_DONE head=<id>`.
- Never move a branch over work that exists only on your side: stop and ask the user.
