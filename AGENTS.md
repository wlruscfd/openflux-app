# AGENTS.md

## Code style

- **No comments in code.** The owner does not want them. Name things clearly and let the code
  speak for itself.
- Keep commit messages descriptive - that is where the reasoning belongs.

## Commands

- Kotlin compile: `.\gradlew.bat :app:compileDebugKotlin --console=plain -q`
- Full APK: `.\gradlew.bat :app:assembleDebug`

## Shared OpenFlux workspace

If the parent directory contains the OpenFlux workspace with both `../AGENTS.md` and `../STATE.md`, read them and the latest entry in `../docs/work/LOG.md` before starting. Follow the parent handoff rules. Record significant results, decisions, failures and unfinished work in the appropriate workspace files during work and before stopping. Keep private workspace details out of this repository.
