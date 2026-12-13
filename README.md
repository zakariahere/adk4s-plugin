# adk4s plugin for Claude Code

A Claude Code plugin that teaches Claude to build **AI agents** in **Scala** with
[adk4s](https://github.com/zakariahere/adk4s), a port of Google's Agent Development Kit for Java to Cats Effect 3
and fs2.

> **Unofficial.** adk4s and this plugin are community projects. They are not affiliated with or endorsed by Google.

adk4s appeared in December 2026, after current models were trained. Without help, a model writes ADK for Java's
`LlmAgent.builder()`, Python's `Agent(model="gemini-...")`, RxJava streams, or methods that do not exist. It also
misses the traps that ADK keeps: an agent used as a tool needs its own model, `{key}` in an instruction fails the
run when the key is missing, and a `LoopAgent` with nothing to stop it never ends. With this plugin installed,
Claude knows the real API and those rules, and can take an agent from an empty folder to a tested sbt project
that chats with any OpenAI-compatible model.

## Install

adk4s is not on Maven Central yet. Build it once:

```
git clone https://github.com/zakariahere/adk4s && cd adk4s && sbt +publishLocal
```

Then, in Claude Code:

```
/plugin marketplace add zakariahere/adk4s-plugin
/plugin install adk4s@adk4s-plugin
```

From a shell: `claude plugin marketplace add zakariahere/adk4s-plugin`, then
`claude plugin install adk4s@adk4s-plugin`.

## What is inside

| Component | What it does |
|---|---|
| Skill `adk4s` | Loads whenever Scala code builds agents with adk4s. It holds eleven rules that recall gets wrong, plus eight short references: agents and callbacks, tools, multi-agent systems, models (OpenAI-compatible servers, Claude, your own), runner and sessions, MCP tools, tracing, testing. |
| Skill `new-agent` (`/adk4s:new-agent <what it should do>`) | The end-to-end path: pin down the tools and the agents, scaffold an sbt project, write typed tools, test the agent with a scripted model, then chat with it on a real one. |
| Agent `adk4s-reviewer` | A read-only review of adk4s code: APIs from ADK for Java or Python, agent tools without a model, unbounded loops, missing template keys, clients opened per call, exceptions where error results belong, secrets in code or traces, missing tests. |
| Hooks | `SessionStart` notes when the project depends on adk4s. After each edit, `PostToolUse` warns (never blocks) on ADK for Java imports, builders, model-name strings, API keys in code, a `LoopAgent` without `maxIterations`, `unsafeRunSync`, adk4s versions that do not exist, and `adk4s-anthropic` on Scala 3. Node only, so they run on macOS, Linux and Windows. |
| Evals | Five `claude plugin eval` cases: a first agent with a tool, a help desk with transfers, an agent tool and scripted tests, MCP tools from a stdio server, a review of planted bugs, and a check that the skill stays out of ADK for Python. |

## Why you can trust the examples

Every Scala snippet in the skills is a region of a file in [`verify/`](verify). That sbt project depends on adk4s
(published locally from its repository) and compiles on **Scala 3 and 2.13**. Its tests run the snippets with a
scripted model and prove what the skill says, for example that a sub-agent keeps the conversation after a
transfer, that a long-running tool resumes on the app's answer, and that an agent used as a tool spends its
caller's LLM-call budget. `node scripts/snippets.mjs --check` fails CI when a Markdown block differs from its
source region. The `new-agent` template is a real sbt project that CI tests too.

When adk4s releases a new version, bump `adk4s` in `verify/build.sbt`, `adk4sVersion` in the template's
`build.sbt` and `ADK4S_VERSION` in `hooks/rules.mjs`, fix whatever breaks, and re-run `node scripts/snippets.mjs`.

## Developing

```
node --test test/hooks.test.mjs          # hook rules and scripts
node scripts/snippets.mjs                # copy verify/ regions into the skills' Markdown (--check: verify only)
cd verify && sbt +test                   # snippets compile and pass against adk4s, Scala 3 and 2.13
claude plugin validate . && claude plugin validate ./plugins/adk4s
```

To try the plugin from a checkout without installing it: `claude --plugin-dir ./plugins/adk4s`.

### Evals

The cases write files, so grant `Write` and `Edit`. A full run is 5 cases × 3 runs × 2 arms (with and without the
plugin) and spends real tokens:

```
cd plugins/adk4s
claude plugin eval . --allow-tools Write Edit
claude plugin eval . --allow-tools Write Edit --case hello-agent --runs 1 --ablation none   # one cheap run
```

The graders check the files the agent wrote (regex), whether the skill fired (`tool_used`), and a rubric per case
(`llm`). They do not compile the generated code: the eval sandbox has no sbt or network. That is what `verify/`
is for.

## License

Apache 2.0. See [LICENSE](LICENSE).
