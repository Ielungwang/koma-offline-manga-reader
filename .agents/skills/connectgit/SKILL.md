---
name: connectgit
description: Verify GitHub authentication, repository remote, and branch tracking for this repo.
---

# connectgit

1. Run `gh auth status` to verify GitHub CLI authentication.
2. Run `git remote -v` and `git status -sb` inside the repository.
3. If `origin` is missing, configure it with `git remote add origin https://github.com/Ielungwang/koma-offline-manga-reader.git`.
4. Confirm the active branch (default `main`) and report readiness.
