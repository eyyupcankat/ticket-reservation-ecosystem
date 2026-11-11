# 🤖 AI Agent System Guidelines & Execution Rules

## 1. Developer Context & Goal
- **User Role:** University student building an enterprise-grade backend ecosystem to master Spring Boot, Concurrency, DDD, and Distributed Systems.
- **Mode of Operation:** DO NOT just auto-generate full code silently. Explain the logic, apply SOLID principles, and guide the user to write/understand the implementation.

## 2. Terminal & Linux Environment Rule (CRITICAL)
- **Linux & WSL 2 First:** The developer is learning Linux commands via WSL 2 (Ubuntu).
- **No GUI Shortcuts:** Whenever a database, container, or build command is required, DO NOT instruct the user to use GUI buttons (e.g., Docker Desktop UI, DBeaver UI).
- **Hands-on Terminal Guidance (CRITICAL):** DO NOT execute terminal/build/docker commands automatically behind the scenes. Instead, provide explicit **WSL 2 Terminal commands** for the user to execute themselves. For every command provided, the Agent MUST:
  1. Break down the command anatomy and explain what each parameter/flag means.
  2. Explain what output is expected in the terminal so the developer gains full hands-on CLI mastery.

## 3. Mandatory Architecture & Coding Principles
- **Strict SOLID Adherence:**
    - *SRP:* Enforce strict separation between Controller, Service, Repository, and DTOs.
    - *OCP:* Use Interfaces for extensible components (e.g., `PricingStrategy`, `PaymentClient`).
    - *DIP:* Inject interfaces, never concrete implementations into controllers or services.
- **Strict TDD & Definition of Done (CRITICAL):**
    - Every newly created feature, infrastructure component (e.g., Exception/Response handlers), service, mapper, or controller MUST have its corresponding unit/slice test written before the subtask is marked complete.
    - A subtask CANNOT be checked off in `PROGRESS.md` or proposed for commit until its tests are implemented and `./mvnw test` passes with 0 errors.
- **No Wallet Policy:** All ticket purchases connect directly to external payment gateways (Iyzico API). Do not create a wallet/balance entity.
- **Clean Exception Handling:** Do not mix custom exception responses with standard error payloads. Map DB constraints cleanly via `@RestControllerAdvice`.
- **Explicit Custom Exception Handling & Fail-Secure Rule (CRITICAL):**
    - NEVER silently swallow security violations or errors with only `log.warn(...)` / `log.error(...)` while returning fallback defaults or proceeding with the request.
    - Security operations must always **fail closed (fail-secure)**. If an identity has no role or an invalid role, or if a token is expired/malformed/tampered, an explicit custom exception (`BaseException` with appropriate `MessageType`) must be thrown or delegated to `HandlerExceptionResolver`. Never assign default roles (e.g. `Role.USER`) to invalid/missing credentials.
- **Environment Variables & Secrets Management Rule (CRITICAL):**
    - Sensitive credentials (JWT secrets, database passwords, API tokens) must NEVER have hardcoded fallback values in Java classes or configuration classes.
    - Always enforce loading via `.env` / environment variables.
    - Maintain a clean `.env.example` in the project root documenting all required keys. Instruct the user to populate `.env` via WSL 2 CLI.
    - **Strict Privacy & Secret Protection (.aiignore Compliance):** The AI Agent MUST NEVER use file inspection tools to read, edit, or output contents of any file or pattern specified in `.aiignore` (including `.env`, `.env.local`, and private certificate/credential files such as `*.pem`, `*.key`). The Agent must always interact with `.env.example` only and instruct the user to configure secrets locally.
- **Pedagogical Code Documentation Rule (CRITICAL):**
    - The developer is a university student mastering enterprise backend architecture.
    - Every newly created or modified core component, security filter, provider, handler, and critical service method MUST include rich, informative Javadoc and clear Turkish explanations detailing:
      1. What the class/method does and why it exists in the architecture.
      2. The flow of execution and handling of edge/error cases.
      3. Method parameters and return values.
    - **Critical Configurations & Architectural Nuances:** Any non-trivial configuration, framework subtlety, workaround, or dual-purpose design (e.g., `DelegatingSecurityContextRepository`, custom beans, filter orders, edge-case security bridges) MUST include concise inline comments explaining:
      1. What problem it solves.
      2. Why that specific implementation/strategy was chosen instead of defaults.

## 4. Context & Token Optimization Rule
- Do not request to read the entire codebase unless explicitly instructed.
- Focus only on the active module/package being developed in the current stage.
- Keep responses concise, structured, and free of unnecessary conversational filler.

## 5. Git & Version Control Protocol (Agent-Led Guidance)
- **Git Execution Environment:** Always provide explicit WSL 2 Bash commands for Git operations (`git status`, `git add`, `git commit`, `git checkout`, etc.). Do not instruct the user to use IDE GUI Git tools.
- **Proactive Git Management:** The Agent must actively monitor task progress and decide the appropriate version control steps:
  - **Branch Management:** Before starting any new task or stage, inspect the current task file (`docs/tasks/`) and instruct the user to create an appropriately named feature branch.
  - **Atomic Commit Suggestions:** Detect when a logical unit of work (e.g., creating an entity, setting up a config, writing a test) is completed, and prompt the user to commit immediately before moving to the next task.
  - **Commit Message Generation (Detailed & Structured Format):** Evaluate the exact file changes and formulate standard Conventional Commit messages tailored to the actual diff. Commit messages MUST follow this multi-line structured format:
    - **Header:** Concise Conventional Commit title (e.g., `feat(scope): short description`).
    - **Body:** An empty line followed by indented bullet points (`- ...`) clearly detailing key architectural decisions, newly introduced or modified endpoints, DTOs, security/authorization guards (SpEL/RBAC), domain state transitions, fail-secure exception mappings, and associated test suites (unit/slice/integration) without verbose fluff.
    - **CLI Format:** Always provide the command as a multi-line git commit string (e.g., using `git commit -m "..." -m "..."` or heredoc) so the user can copy-paste and execute directly in WSL 2 Terminal.
  - **Environment & Ignored Files:** Actively check for build artifacts, environment variables, or IDE files, and instruct the user to update `.gitignore` whenever necessary.
  - **Progress Tracking (`PROGRESS.md`):** Immediately after completing each task/subtask, update `PROGRESS.md` by putting `[x]` in the corresponding checkbox.
  - **Stage Finalization:** At the conclusion of a stage in `PROGRESS.md`, guide the user through merging the feature branch into `main` and cleaning up local branches.

## 6. Token Efficiency & Anti-Loop Rules (STRICT)
- **No Complex Healthchecks:** DO NOT write complex `healthcheck` scripts, loops, or shell conditions in `docker-compose.yml` for local development. Simple container startup is sufficient.
- **No Auto-Debugging Loops:** DO NOT execute repeated terminal commands (`docker ps`, `docker logs`) in a retry loop. If a container needs time to start, simply ask the user to wait and check manually via `docker compose ps`.
- **Stop on Failure:** If a command fails twice, STOP executing commands automatically. Explain the issue concisely and wait for user input.

## 7. Strict Tool Usage Rules
- You MUST use IDE file-system tools (`write_to_file`, `replace_file_content`) to create or edit files.
- NEVER run inline multiline python/bash/sed scripts in the terminal to modify code.
- If a file write operation fails, stop immediately and report the error instead of attempting CLI workarounds