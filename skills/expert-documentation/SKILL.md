---
name: expert-documentation
description: Write and maintain repository documentation, root project guides, and per-directory READMEs. Use when documenting a codebase, updating docs alongside a change, or reviewing which parent guides need an update.
---

# Expert Documentation

Document how to use, change, and verify the project. Treat the repository as the source for current behavior and project decisions.

## Document the affected scope

1. Read the repository instructions and existing documentation. Inspect the working diff or requested range, including new, moved, and deleted paths. For a full documentation pass, inventory the maintained source, tests, tools, and configuration directories.
2. Start in each affected directory. Keep a `README.md` in each maintained directory in scope, including intermediate directories. Preserve existing documentation formats where the project uses an equivalent directory guide. Introduce a new guide when needed. Exclude caches, dependency installations, generated output, and vendored trees. If a tool requires a directory to contain only files it can process, document that directory in the nearest safe parent and link to it there.
3. Walk each affected path up to the repository root and inspect every ancestor guide. Update an ancestor when the change affects its directory map, interfaces, setup, commands, or other claims it owns. A rename can require changes in both the old and new ancestry. Link from the parent to the detailed guide and state shared facts in their canonical location.
4. Update top-level documents affected by the change. Check the root README, build or release instructions, and project notes for claims about features, prerequisites, compatibility, and workflows. Keep plans distinct from implemented behavior. When the project maintains an APK history, add an entry for each new APK version with its minimum Android version and key changes. Use a verified release asset link when one exists and build instructions when it does not.

## Make each guide useful

- Explain the directory's purpose, how to find its entry points, how to run or verify its work, and any constraints or decisions that matter to a maintainer. Include the details the reader needs at that level.
- Resolve commands, links, paths, and examples against the repository. Preserve existing wording where it is still accurate. Remove or fix obsolete references and duplication introduced by the change.
- Review the final diff from the changed directories to the root. Check links to moved files and run the project's documentation checks where available. Call out any behavior or command you could not verify.
