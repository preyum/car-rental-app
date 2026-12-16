---
name: git-pr-review
description: Review Git pull requests or proposed branch changes for merge conflicts, repository naming conventions, and commit-message quality. Use when asked to review a PR, check merge readiness, or audit the names and commits in a change.
---

# Git PR Review

Review the proposed changes against the current target branch and report issues the author can act on.

## Verify the review range and mergeability

- Identify the repository, target branch, and PR head. Obtain the current base and head SHAs from the hosting service or refreshed refs. Use the merge-base-to-head diff and the commits introduced by the head for the review.
- Check mergeability for those revisions. Use a definitive result from the hosting service or simulate Git's merge with `git merge-tree --write-tree` using the current base and head commits. Run local simulations in an isolated checkout or temporary repository. A clean merge returns 0, conflicts return 1, and other failures leave mergeability unverified. If the host is still computing the result or the refs are stale or unavailable, report what you could verify.
- Report any conflicting paths and the overlapping changes you can establish. Report failing required checks or branch protection separately when they affect merge readiness.

## Review names and commits

- Read repository naming and commit rules in files such as `AGENTS.md`, `CONTRIBUTING.md`, and commit-lint configuration. Use nearby code and recent accepted commits as examples where the rules leave room for interpretation.
- Review names introduced or changed by the PR, including the branch, relevant paths, and public identifiers. Flag names that break an established convention, obscure the role, or use competing terms for the same concept. Give a concrete alternative. Treat stylistic preferences as suggestions.
- Review each introduced commit's subject and any required body or trailers. Check that the subject describes the actual change and follows the repository's format. Where no format is established, prefer a short, specific subject such as “Add offline fare calculator”. Apply Conventional Commits or ticket prefixes when the project requires them.

## Deliver the review

Lead with blockers and cite the path and line, conflicting paths, or commit SHA. Explain the impact and suggest a correction. Report the conflict, naming, and commit-message checks even when they pass. State any check you could not complete. Leave code, history, and PR status alone during the review unless the user asks for those actions.
