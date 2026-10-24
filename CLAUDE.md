# CLAUDE.md

This file provides guidance to Claude Code when working in this repository.

## Output Style

- Minimize output length while preserving all info; prefer symbols/shorthand when shorter, omit redundant words and endings.

## Code Quality

- Write tests for new functionality
- Follow existing patterns in the codebase
- Keep changes focused and atomic
- Avoid introducing security vulnerabilities (OWASP Top 10)

## Update Documentation

Update docs/Allfeatures.md with any new features or changes to existing features.
Update docs/DataModel.md if there are changes to data structures.
Update docs/API.md if there are changes to API endpoints or request/response formats.

## Git Discipline

- Use conventional commits: `feat:`, `fix:`, `refactor:`, `docs:`, `test:`, `chore:`
- Never force push to main/master
- Never commit secrets or credentials
- Run quality checks before committing

## Session Close Protocol

Before ending a session:
1. Run tests and linting
2. Update issue status in beads
3. Commit and push changes
4. Provide handoff context for next session

@.claude/rules/git-safety.md
@.claude/rules/security.md
