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
Draft a compact how to start guide for me, If I need to set up it in Ubuntu and OpenIDE

Suppose I need to use it in my `~/my-projects/my-some-great-project`

Use your knowledge, internet search and read the whole file, don't read any other files or directories

The start guide should contain information on Kotlin, Java and OS version
with which this documentation was built (since it is build with the
same copilot). It should describe all variables in `.env` file. It should also
suggest user to take `.env` and Dockerfile from this project repository as a point to start with

# As

Now I have all the information needed. Here's your compact how-to-start guide:

---

# My-Copilot: How to Start Guide

## Environment This Documentation Was Built With

| Component | Version |
|-----------|---------|
| **OS** | Ubuntu 25.04 |
| **Java (JRE)** | 21.0.9+10-Ubuntu-125.04 |
| **Kotlin** | 2.3.21-release-298 |
| **Docker** | required (for `runScript` sandbox) |
| **IDE** | IntelliJ IDEA / OpenIDE (Community or Ultimate) |
| **Copilot version** | v1.3.1 |
| **Koog framework** | 1.3.0 |

> **Minimum requirements:** Java 17+ (script is compiled with `-jvm-target 17`), Kotlin 1.9+ (for `.kts` scripting with `@file:DependsOn`), Docker Engine for sandboxed script execution.

---

## 1. Install Prerequisites (Ubuntu)

```bash
# Java 21
sudo apt update && sudo apt install -y openjdk-21-jdk

# Kotlin (latest)
curl -s https://get.sdkman.io | bash
source ~/.sdkman/bin/sdkman-init.sh
sdk install kotlin

# Docker
sudo apt install -y docker.io
sudo usermod -aG docker $USER   # log out/in afterwards

# IntelliJ IDEA (OpenIDE) — via snap or download from jetbrains.com
sudo snap install intellij-idea-community --classic
```

---

## 2. Project Layout

Place the copilot files into an **assistant folder** inside your project (as recommended by the Doc hints):

```
~/my-projects/my-some-great-project/
├── assistant/              ← copilot lives here
│   ├── copilot-v2.main.kts
│   ├── Dockerfile
│   ├── .env
│   └── prompt.md           ← your dialogue file
├── src/                    ← your actual project code
└── ...
```

> **Doc hint:** *"I usually place the copilot, Dockerfile and `.env` and dialogue files into project assistant folder"*

**Take the `.env` and `Dockerfile` from the [my-copilot repository](https://github.com/fiddlededee/my-copilot) as your starting point**, then customize them for your project.

---

## 3. The `.env` File — All Variables Explained

Create `assistant/.env`. Below is every variable the script reads, with defaults and purpose:

```ini
# ─── LLM Provider ────────────────────────────────────────────
# "kodik"    — KodikRouter (OpenRouter-compatible, works in Russia)
# "dashscope" — Alibaba Cloud Dashscope (cheapest with token plan)
LLM_PROVIDER_CONFIG=kodik

# ─── API Keys ────────────────────────────────────────────────
# For "kodik" or any OpenRouter-compatible provider
# (Doc hint: "ORKEY because Open Router Koog adapter is used,
#  but it is a key of any provider")
ORKEY=your-kodik-or-openrouter-api-key-here

# For "dashscope" (Alibaba Cloud)
DSKEY=your-dashscope-api-key-here

# ─── Model Selection ─────────────────────────────────────────
# Main model for general tasks (default: qwen/qwen3.7-plus)
LLM_GENERAL=qwen/qwen3.7-plus

# Optional: separate model for web search sub-agent
# (if unset, falls back to LLM_GENERAL)
# LLM_SEARCH=qwen/qwen3.7-plus

# Optional: separate model for image/vision analysis
# (if unset, falls back to LLM_GENERAL)
# LLM_VISION=qwen/qwen3.7-plus

# Enable extended thinking / reasoning mode (default: true)
LLM_THINKING=true

# ─── Tool Control ────────────────────────────────────────────
# Comma/semicolon-separated list of enabled tools.
# Supports abbreviations (camelCase first letters).
# Prefix with "-" to exclude. If unset — ALL tools are active.
# Example: "rf;rd;mf;si" enables only readFile, readDirectory,
#          modifyFile, searchInternet
# Example: "-rs" enables everything EXCEPT runScript
# TOOLS_ONLY=

# ─── File Modification Safety ────────────────────────────────
# Semicolon-separated list of absolute paths where the copilot
# is allowed to modify/create files DIRECTLY (no .proposal files).
# If empty — all modifications go through .proposal files for review.
# Example: /home/user/my-projects/my-some-great-project/src
DIRECT_MODIFICATION_PATH_LIST=

# ─── Limits ──────────────────────────────────────────────────
# Initial character limit for readFile tool (default: 40000)
START_READ_LIMIT=40000

# Max input tokens before the agent stops to prevent runaway
# context growth (default: 100000)
TOKEN_BARRIER=100000

# ─── Predefined Command ──────────────────────────────────────
# Bash command executed by the runPredefinedCommand tool.
# Useful for build/test commands specific to your project.
# Default: "echo Hello from process"
PREDEFINED_COMMAND=./gradlew build

# ─── MCP Tool Servers (optional) ─────────────────────────────
# Connect external MCP (Model Context Protocol) tool servers.
# Format: MCP_SSE_<name>=<SSE_URL>::<tool_filter>
# Tool filter is optional, same syntax as TOOLS_ONLY.
# Example:
# MCP_SSE_IDE=http://127.0.0.1:64342/sse;;rf;mf;text_search
```

---

## 4. Dockerfile (Starting Point)

Copy the `Dockerfile` from the repository. It defines the sandbox environment where `runScript` tool executes bash scripts. The parent directory (`..` relative to `assistant/`, i.e. your project root) is mounted as `/workspace` inside the container.

---

## 5. Running from IntelliJ IDEA / OpenIDE

Per the Doc hints, the recommended way is via **External Tools** with a hotkey:

1. **File → Settings → Tools → External Tools** → click **+**
2. Configure:
   | Field | Value |
   |-------|-------|
   | **Name** | `Run Copilot` |
   | **Program** | `kotlin` |
   | **Arguments** | `-script copilot-v2.main.kts prompt.md` |
   | **Working directory** | `$ProjectFileDir$/assistant` |
3. Assign a hotkey: **Settings → Keymap** → search "Run Copilot" → e.g. `Ctrl+Shift+C`
4. Open `assistant/prompt.md`, write your task, press the hotkey.

---

## 6. Quick Start Workflow

```bash
cd ~/my-projects/my-some-great-project
mkdir -p assistant && cd assistant

# Download copilot script and starter files
curl -O https://raw.githubusercontent.com/fiddlededee/my-copilot/refs/heads/main/copilot-v2.main.kts
# (also grab Dockerfile and .env from the repo)

# Edit .env with your API key and preferences
nano .env

# Create your first prompt
echo "# Us\n\nExplain the project structure" > prompt.md

# Run it
kotlin -script copilot-v2.main.kts prompt.md
```

The copilot reads `prompt.md`, talks to the LLM, calls tools as needed, and appends its response back into `prompt.md` using `# As` / `# Us` markers — making the full conversation persistent and reviewable.

---

## Key Doc Hint Summary

| Hint | Meaning |
|------|---------|
| *"best way is to use with some IDE and a hotkey"* | Bind the script to a keyboard shortcut |
| *"Open-IDE, IntelliJ -- with external tools"* | Use External Tools feature in IntelliJ |
| *"place copilot, Dockerfile, .env into project assistant folder"* | Keep all copilot files together in a subfolder |
| *"standard LLM Providers are just for example"* | You can add any Koog-supported provider |
| *"Dashscope -- very cheap with their token plan"* | Dashscope is the cost-effective choice |
| *"ORKEY ... is a key of any provider"* | The `ORKEY` variable works for Kodik/OpenRouter/Selectel |

# Us