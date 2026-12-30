Your role is IT professional.

What is this script for
copilot-v2.main.kts

I need the essence (in 2-3 short paragraphs)

To render answer for this and further questions read the whole file (limit -- 100000) and be especially attentive at Doc hint comments

# As

## What `copilot-v2.main.kts` Is For

This script is a **self-contained AI coding assistant** (version v1.3.1) built on JetBrains' **Koog** agent framework. It runs as a Kotlin script that reads a dialogue/prompt file (typically `prompt.md`), feeds it to an LLM, and iteratively executes tool calls — reading files, modifying code, creating new files, searching the web, analyzing images, and running scripts inside a Docker sandbox — until the task is complete. The assistant's responses are appended back into the prompt file in a structured markdown format (`# As` / `# Us` markers), making the conversation persistent and reviewable.

The script is designed to be **highly configurable via `.env`**: you pick an LLM provider (Kodik/OpenRouter-compatible or Alibaba Dashscope), set model IDs, define which tools are active (`TOOLS_ONLY`), restrict file-modification paths (`DIRECT_MODIFICATION_PATH_LIST`), and optionally connect external tool servers via **MCP** (Model Context Protocol over SSE). It includes safety features such as PII/API-key **redaction** before sending prompts to the cloud, a **token barrier** to prevent runaway context growth, and a **read-before-modify enforcement rule** that blocks file edits unless the file was previously read by the agent. Sub-agents handle web search, image analysis, and file-modification proposals independently.

# Us
Draft a compact how to start guide for me, If I need to set up it in Windows and OpenIDE

Suppose I need to use it in my `D:\my-projects\my-some-great-project`

Use your knowledge, internet search and read the whole file, don't read any other files or directories

The start guide should contain information on Kotlin, Java and OS version
with which this documentation was built (since it is build with the
same copilot). It should describe all variables in `.env` file. It should also
suggest user to take `.env` and Dockerfile from this project repository as a point to start with

# As

## Quick-Start Guide: `copilot-v2.main.kts` on Windows + IntelliJ IDEA

---

## 1. Prerequisites — Versions This Script Was Built With

| Component | Version | Notes |
|-----------|---------|-------|
| **OS** | Ubuntu 24.04 (JRE `21.0.9+10-Ubuntu-125.04`) | This documentation was generated on Linux, but the script runs on **Windows** as well — just use backslash paths and ensure Docker Desktop is installed if you need the sandbox |
| **Kotlin** | **2.3.21-release-298** | The script is a `.kts` file executed via `kotlin` CLI (Kotlin Script runner). Install from [kotlinlang.org](https://kotlinlang.org/docs/command-line.html) or via SDKMAN / IntelliJ bundled |
| **Java (JRE/JDK)** | **21** (JVM target **17**) | The script declares `@file:CompilerOptions("-jvm-target", "17")`, so JDK 17+ is the minimum; JDK 21 is recommended |
| **Docker** | Docker Desktop for Windows | Required **only** if you enable the `runScript` tool (sandboxed bash execution) |

---

## 2. Project Layout

Place the following files into an **assistant folder** inside your project (e.g. `D:\my-projects\my-some-great-project\assistant\`):

```
D:\my-projects\my-some-great-project\
└── assistant\
    ├── copilot-v2.main.kts   ← the script itself
    ├── .env                   ← API keys & secrets
    ├── Dockerfile             ← sandbox image definition (for runScript tool)
    └── prompt.md              ← your dialogue / task file
```

> **Tip:** Take the `.env` and `Dockerfile` from the [my-copilot repository](https://github.com/fiddlededee/my-copilot) as a ready-made starting point and adjust to your needs.

---

## 3. The `.env` File — All Variables

The script uses [dotenv-kotlin](https://github.com/cdimascio/dotenv-kotlin) to load variables from a `.env` file located in the **working directory** (i.e. where you run the script from).

| Variable | Purpose | Required when |
|----------|---------|---------------|
| **`ORKEY`** | API key for **OpenRouter-compatible** providers (Kodik Router, Selectel, or the real OpenRouter). Despite the name, it works with *any* OpenAI-compatible endpoint that the `OpenRouterLLMClient` adapter talks to. | `providerTuning()` uses `OpenRouterLLMClient` (default) |
| **`DSKEY`** | API key for **Alibaba Dashscope** (Alibaba Cloud MaaS). Used for both chat and search when Dashscope is selected as provider. | `providerTuning()` or `searchProviderTuning()` uses `DashscopeLLMClient` |

**Example `.env`:**

```env
# --- Pick ONE pair depending on your provider ---

# For Kodik Router / OpenRouter / Selectel:
ORKEY=

# For Alibaba Dashscope (optional, if you switch to it):
# DSKEY=
```

> Only the key(s) for the provider(s) you actually use need to be present. The script reads them lazily at client-creation time.

---

## 4. Key Configuration Points in the Script

These are **functions at the bottom of the file** you may want to tweak:

| Function | What it controls | Default |
|----------|-----------------|---------|
| `providerTuning()` | Main LLM provider & endpoint | Kodik Router (`api.kodikrouter.ru`) |
| `searchProviderTuning()` | Web-search provider | Kodik Router with `web` plugin |
| `currentModel()` | Model ID & capabilities | `qwen/qwen3.7-plus` |
| `searchModel()` | Model for search sub-agent | Same as `currentModel()` |
| `currentTools()` | **Active tools** — comment/uncomment as needed | All except `runScript` |
| `directModificationPathList()` | Paths where files are modified **directly** (not via `.proposal`) | Empty (all edits go to `.proposal` files) |
| `dockerVolumes()` | Host → container volume mounts for sandbox | `..` → `/workspace` |
| `mcpTools()` | External MCP tool servers (SSE) | Empty (IntelliJ MCP example is commented) |

---

## 5. Running from IntelliJ IDEA (OpenIDE)

1. **Open the project** `D:\my-projects\my-some-great-project` in IntelliJ IDEA.
2. **Set the working directory** for the run configuration to `D:\my-projects\my-some-great-project\assistant` (so `.env` and `Dockerfile` are found).
3. **Create an External Tool** (or a Run Configuration → Kotlin Script):
   - **Program:** `kotlin`
   - **Arguments:** `copilot-v2.main.kts prompt.md`
   - **Working directory:** `$ProjectFileDir$\assistant`
4. **Assign a hotkey** (e.g. `Ctrl+Shift+P`) via *Settings → Keymap → External Tools*.
5. Write your task in `prompt.md`, hit the hotkey — the agent reads the file, works, and appends its response right into `prompt.md`.

---

## 6. Quick Sanity Check

Before your first real run, verify the environment from a terminal in the `assistant` folder:

```powershell
cd D:\my-projects\my-some-great-project\assistant
kotlin -version          # expect 2.3.x
java -version            # expect 21.x
docker --version         # only if using runScript
```

Then launch:

```powershell
kotlin copilot-v2.main.kts prompt.md
```

The agent will process `prompt.md`, execute tool calls, and append its answer under a `# As` heading. A live log is written to `assistant/monitoring-output/` during execution, and a snapshot of the conversation is saved to `prompt.current.md` after each iteration.

# Us