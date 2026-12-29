---
name: push
description: Sync AI_SYNC_LOG.md, commit verified changes, and push to GitHub.
---

# push

1. Ensure `.agents/skills/` (`connectgit`, `push`, `pull`) and `AGENTS.md` are up to date.
2. Append a concise entry to `AI_SYNC_LOG.md` documenting changes, rules, fixes, and skill updates while keeping the top cross-AI sync directive intact.
3. Run `scripts/verify_all.sh` to confirm all tests and spec checks pass.
4. Stage changes, commit with a clear message, and push to `origin` (`git push -u origin main`).
