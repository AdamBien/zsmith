# zsmith

Zero-dependency AI agent harness with tool execution, SKILL.md and agentic loop support. The entire agent implementation is a single **296 KB** jar, with no external libraries, only the JDK 25. Optionally integrates with [LightMetal](#lightmetal-embedded-local-inference) for fully on-device GGUF inference on Apple Silicon: drop `lightmetal.jar` on the classpath and it is auto-selected, no code or config change required. An agent can also serve itself over HTTP and bring its own browser UI: `withConsole(port)` adds a terminal-style [web console](#web-console), built with web components and shipped inside the same jar.

![zsmith](zsmith.png)

## Requirements

- **Java 25+**: uses implicit classes, text blocks, records, and source-file mode
- **An LLM**: an **Anthropic API key** (`anthropic.api.key` in `~/.zsmith/app.properties` or as a system property) for the default provider, or any [alternative provider](#alternative-llm-providers): [Amazon Bedrock Mantle](#amazon-bedrock-mantle), an [OpenAI-compatible endpoint](#openai-endpoint) (including a keyless local Ollama, LM Studio, llama.cpp or vLLM), or [LightMetal](#lightmetal-embedded-local-inference) on Apple Silicon for in-process GGUF inference with no key and no network
- **The jar**: `zsinstall` fetches a prebuilt `zbo/zsmith.jar`, no build required. Building from source needs [zb](https://github.com/AdamBien/zb): run `zb.sh` in `zsmith/` (no Maven/Gradle)

## Installation

Fetch the latest prebuilt `zsmith.jar` into `./zbo/` without cloning or building:

```bash
curl -O https://raw.githubusercontent.com/AdamBien/zsmith/main/zsinstall
chmod +x zsinstall
./zsinstall
```

`zsinstall` is a single-file Java 25 script that downloads the latest release asset from GitHub into `./zbo/zsmith.jar`, matching the `-cp zbo/zsmith.jar` shebang used by the example agents. Re-run any time to upgrade.

Based on the [`java-cli-script`](https://airails.dev) skill from [airails.dev](https://airails.dev): single-file, zero-dependency, shebang-launched Java 25 utilities. Optional local inference via [LightMetal](https://github.com/AdamBien/lightmetal), a Java 25 GGUF runner for Apple Silicon's Metal via the Foreign Function & Memory API.

## Quick Start

Install the jar, add your API key, and run your first agent in under a minute.

**1. Install the jar** (see [Installation](#installation)). It is copied to: `./zbo/zsmith.jar`.

**2. Add your Anthropic API key** to `~/.zsmith/app.properties`:

```properties
anthropic.api.key=sk-ant-...
```

**3. Save this as `calculator`** (no file extension) in the same directory as `zbo/`:

```java
#!/usr/bin/java --class-path=zbo/zsmith.jar --source 25

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.tools.boundary.Tools;

void main() {
    var calculator = new Agent("calculator", """
            You are a calculator assistant.
            1. Use the user_question tool to ask the user for a math expression.
            2. Use the calculator tool to evaluate it.
            3. Show the result to the user.
            4. Loop until the user types 'quit'.
            """)
            .withTools(Tools.USER_QUESTION, Tools.USER_MESSAGE, Tools.CALCULATOR);
    calculator.act();
}
```

**4. Make it executable and run it:**

```bash
chmod +x calculator
./calculator
```

The agent asks for a math expression, evaluates it with the `calculator` tool, prints the result, and loops until you type `quit`. No build step: Java 25 runs the script directly against the prebuilt jar.

**Running without an API key.** On Apple Silicon you can skip step 2 entirely: drop [`lightmetal.jar`](#lightmetal-embedded-local-inference) on the classpath and zsmith auto-selects local GGUF inference, with no key and no network. Adjust the shebang in step 3:

```java
#!/usr/bin/java --class-path=zbo/zsmith.jar:lightmetal.jar --enable-native-access=ALL-UNNAMED --source 25
```

The agent code is unchanged. See [LightMetal](#lightmetal-embedded-local-inference) for model configuration.

Once this works, read on for the library API, tool profiles, and configuration. To talk to an agent from a browser instead of the terminal, see the [web console](#web-console).

## Usage

```java
var agent = new Agent("calculator", "You are a helpful assistant.")
        .withTools(new CalculatorTool(), new CurrentTimeTool());

var response = agent.chat("What is 42 * 17?");
```

Agentic execution: `act()` sends `"go"` as the user message, letting the system prompt drive the task:

```java
var agent = new Agent("reporter", "Summarize today's tasks.")
        .withTools(new ReadFileTool(), new CurrentTimeTool());

var response = agent.act();
```

## Tool Profiles

Predefined tool groupings for common use cases:

```java
var agent = new Agent("assistant")
        .withUserIOTools()   // user_message, user_question, user_confirmation
        .withFileIOTools()   // every sandboxed file tool, plus read_any_file and write_any_file
        .withAllTools();     // every tool in the Tools enum
```

`withAllTools()` includes all tools from the `Tools` enum. Sandboxed file tools (`read_file`, `write_file`, `list_files`) require `withFileIOTools()` because they need a configured `sandbox.path`.

> **`withFileIOTools()` is not a sandbox.** It grants the seven sandboxed tools *and* `read_any_file` and `write_any_file`, which reach any absolute path on the filesystem. `withAllTools()` includes those two as well, plus `execute_script`. To confine an agent to one directory, use `withSandbox(root, ...)`, which grants only sandboxed handlers and withholds every unconfined one.

`withSandbox(root, tools...)` grants sandboxed file tools on an explicit root directory instead of the configured `sandbox.path`. Select tools via the `SandboxTools` enum, or omit the selection to grant all of them:

```java
var reviewer = new Agent("reviewer", "You review Java code.")
        .withSandbox(repository, SandboxTools.READ_FILE, SandboxTools.SEARCH_FILES);
```

### Launch App Tool

`withLaunchAppTool()` adds a config-driven tool that launches an external application and passes arguments to it:

```java
// Explicit configuration
var agent = new Agent("assistant")
        .withLaunchAppTool("run_tests", "Runs the test suite", "./run-tests.sh");

// From app.properties (launch.tool.name, launch.tool.description, launch.command)
var agent = new Agent("assistant")
        .withLaunchAppTool();
```

Configure in `app.properties`:

```properties
launch.tool.name=run_tests
launch.tool.description=Runs the test suite
launch.command=./run-tests.sh
```

## Configuration

### Required Properties

Add to `~/.zsmith/app.properties` or any properties file in the loading chain:

```properties
anthropic.api.key=sk-ant-...
anthropic.version=2023-06-01
```

### Example: Anthropic Configuration

A complete `~/.zsmith/app.properties` for the native Anthropic API. `llm.provider` and `claude.model` are shown with their defaults, so both lines are optional; listing them makes the active provider and model explicit:

```properties
anthropic.version=2023-06-01
llm.provider=claude
claude.model=claude-opus-4-8
anthropic.api.key=sk-ant-[]
```

### Model

The default Claude model is `claude-opus-4-8`. Override via system property:

```bash
java -Dmodel=sonnet -cp zbo/zsmith.jar MyAgent.java
```

Partial matching works: `sonnet` resolves to `claude-sonnet-4-7`, `4-7` to `claude-opus-4-7`, etc.

### Forcing the First Tool Call

An agent whose first move is meant to be a question dies on turn one when the model writes the question as prose instead of calling `user_question`: no tool use means `end_turn`, and the loop exits. The opening request therefore carries `"tool_choice": {"type": "any"}` on the Anthropic surface, or `"tool_choice": "required"` on the OpenAI-compatible one. See [forcing tool use](https://docs.claude.com/en/docs/agents-and-tools/tool-use/implement-tool-use) and the [OpenAI chat completions reference](https://platform.openai.com/docs/api-reference/chat/create).

Only the opening turn is forced. Demanding a tool call on every turn would remove the agent loop's sole exit condition and leave it running to `maxIterations`. Requests carrying no tools are untouched, since both APIs reject `tool_choice` on its own.

Two openings are left to the model:

- A continued conversation: a subagent delegated to a second time, or a session on its next message. The tool choice is part of what the prompt cache is keyed on, so forcing it for one turn re-writes every earlier message at write price. See [what invalidates the cache](https://docs.claude.com/en/docs/build-with-claude/prompt-caching).
- An agent whose only tool is `report_improvement`. Forced to call something, it reports an improvement nobody noticed, and the answer costs a second turn.
- A model that rejects a forced tool choice. Claude Opus 5.5 answers `tool_choice: any` with a 400, so for `claude.model=claude-opus-5-5` the opening turn is left to the model as well. Amazon Ergo-1.0 is treated the same way until Bedrock documents `tool_choice: required` for it.

Switch it off for an endpoint that does not accept the field, or for an agent whose first answer is legitimately prose:

```properties
llm.require.first.tool.call=false
```

### Properties Loading Order

Loaded in order (each layer overrides the previous):

1. `~/.zsmith/app.properties`: global defaults
2. `./app.properties`: local project defaults
3. `~/.zsmith/[agentName]/app.properties`: global agent-specific
4. `./[agentName]/app.properties`: local agent-specific
5. System properties: highest priority

Only keys present in later files override earlier values; other keys are preserved.

### Tool Permissions

Control which tools require user confirmation before execution. Three permission levels: `allow` (execute silently), `deny` (reject), `confirm` (ask user first). Default is `confirm`.

```properties
tools.permissions.default=confirm
tools.permissions.calculator=allow
tools.permissions.current_time=allow
tools.permissions.execute_script=confirm
tools.permissions.read_any_file=confirm
```

Agent-specific permissions in `~/.zsmith/[agentName]/app.properties` override global defaults:

```properties
# A trusted automation agent
tools.permissions.default=allow
tools.permissions.execute_script=confirm
```

### Logging

Agent output is split by role. What the agent **asks and answers** (prompts, the final response, failures, warnings, and the progress bar) always goes to the console: a question the agent blocks on is useless where nobody can read it. Everything else (turns, tool calls, token counts, wire payloads) is *reporting about* the run and can be sent elsewhere:

```properties
# console (default) | file | both
log.sink=file
```

`file` writes to `~/.zsmith/[agentName]/logs/[agentName]-[pid].log`, beside that agent's memories and recordings, named by process so concurrent runs never overwrite one another. `both` keeps the console copy as well. An unopenable destination degrades to the console with a warning rather than failing the run.

Three high-volume channels are off by default and are the usual reason a terminal becomes unreadable during an interactive run:

```properties
# full outgoing API payload
log.request=true
# full raw API response
log.response=true
# the >> / << wire trace
log.llm=true
```

Switching a channel off keeps it off whatever `log.sink` says; where output goes and whether it is produced are separate questions. Every other channel (`agent`, `tool`, `skill`, `memory`, `tokens`, `subagent`, `debug`, `info`) prints unconditionally and follows `log.sink`.

> Combining `log.request`/`log.response` with an agent that uses `user_question` on the console is what makes prompts scroll away mid-conversation. `log.sink=file` is the fix: you keep the payloads without them competing for the terminal.

### System Prompt

Loaded from `system.prompt` files in order (each layer overrides the previous):

1. `~/.zsmith/[agentName]/system.prompt`: global agent-specific
2. `./[agentName]/system.prompt`: local agent-specific
3. `./system.prompt`: highest priority

If no file is found, the constructor parameter is used as fallback.

### Agent Defaults

Every `new Agent(...)` argument falls back to configuration, so an agent constructed with no arguments is fully configurable from a properties file:

```properties
agent.name=zsmith
agent.system.prompt=You are a helpful assistant.
agent.max.iterations=100
agent.temperature=0.1
```

`agent.max.iterations` bounds the chat loop; reaching it ends the run with "Max iterations reached" rather than looping forever.

### Timeouts

Three independent families, all ISO-8601 durations (`PT10S`, `PT5M`, or whatever `Duration.parse` accepts). Each defaults to a value that fails a stuck call rather than hanging a turn:

| Key | Default | Applies to |
|-----|---------|------------|
| `http.connect.timeout` | `PT10S` | every LLM call (Claude, Bedrock, OpenAI) |
| `http.request.timeout` | `PT5M` | every LLM call (generous, since generation is slow) |
| `fetch.connect.timeout` | `PT10S` | the `fetch_url` tool |
| `fetch.request.timeout` | `PT15S` | the `fetch_url` tool |
| `link.connect.timeout` | `PT10S` | the `check_link` tool |
| `link.request.timeout` | `PT10S` | the `check_link` tool |

Tool timeouts are shorter than LLM timeouts on purpose: a slow page should fail its tool call and let the agent continue, not stall the turn.

`fetch_url` returns up to 20000 chars of a body, and a body stays in the conversation for every later turn. An agent that reads facts off the top of a page, or probes many of them, lowers the default; a single call still asks for more through its `limit` input:

```properties
# chars of a fetched body reported by default, at most 20000
fetch.body.limit=4000
```

### Prompt Caching

**On by default.** The system prompt, tool definitions, and conversation prefix are marked with `cache_control`, so repeated turns re-send the same prefix at the cached rate, visible in the `cache_read` counts on the progress bar and in `RunReport`:

```properties
# switch caching off entirely
claude.cache=false

# optional extended time-to-live, passed through to the API as given
claude.cache.ttl=1h
```

Leave `claude.cache.ttl` unset to use the API default. See [prompt caching](https://docs.claude.com/en/docs/build-with-claude/prompt-caching).

### Thinking and Effort

Both are unset by default and are only sent to models whose capability set declares support; configuring them for a model that lacks it is ignored rather than rejected:

```properties
# adaptive thinking, sent only by models that support it
claude.thinking=adaptive

# only honoured when claude.thinking=adaptive
claude.thinking.display=

# effort level, sent only by models that support it
claude.effort=
```

### Sandbox Traversal

Sandboxed file tools skip version-control and build directories, which are the slowest and least informative part of a checked-out repository. The built-in set is `.git`, `.hg`, `.svn`, `target`, `build`, `out`, `bin`, `zbo`, `node_modules`:

```properties
# a comma separated list, REPLACING the built-in set rather than extending it
tools.sandbox.ignore=.git,target,vendor
```

Setting it to an empty value traverses everything.

### Alternative LLM Providers

> First-time users can skip this section: the default `claude` provider works out of the box. Come back when you want Amazon Bedrock, OpenAI, or local inference.

zsmith ships with three clients, selected at runtime via `llm.provider`:

```properties
# Anthropic Messages API (the default)
llm.provider=claude

# Amazon Bedrock Mantle (Anthropic-compatible, reuses the Claude client)
#llm.provider=bedrock

# OpenAI Chat Completions API
#llm.provider=openai

# local GGUF inference via lightmetal.jar, in-process
#llm.provider=lightmetal
```

Agent code is unchanged either way; request and response are translated internally so the Agent loop only ever sees Anthropic-shaped content blocks.

#### Claude endpoint

By default, requests go to `https://api.anthropic.com/v1/messages`. To point at a local Anthropic-compatible endpoint:

```properties
claude.scheme=http
claude.host=localhost
claude.port=8080
```

`claude.port` is optional; omit it to use the scheme default. `claude.scheme` defaults to `https`, `claude.host` to `api.anthropic.com`.

Any Anthropic-compatible gateway can be reached by overriding these optional knobs. All default to the native Anthropic values, so leaving them unset preserves current behavior:

```properties
# request path
claude.path=/v1/messages

# payload model id; default derived from -Dmodel / enum
claude.model=claude-opus-4-8

# name of the auth header carrying anthropic.api.key
anthropic.auth.header=x-api-key

# adds the anthropic-workspace-id header only when set
anthropic.workspace.id=
```

For a `Bearer`-token gateway, set `anthropic.auth.header=Authorization` and put the prefix in the key: `anthropic.api.key=Bearer <token>`.

#### Amazon Bedrock Mantle

[Amazon Bedrock Mantle](https://docs.aws.amazon.com/bedrock/latest/userguide/bedrock-mantle.html) exposes an Anthropic-compatible Messages API at its `bedrock-mantle` endpoint. It is selected with `llm.provider=bedrock` and reuses the Claude client. Only the **region**, **model**, and **API key** vary; everything else is convention-derived.

Because the native Anthropic and Bedrock settings never collide, **both can live in the same properties file** and you switch between them by flipping a single line:

```properties
# --- switch provider here ---
# native Anthropic API
llm.provider=claude
# Amazon Bedrock Mantle
#llm.provider=bedrock

# --- native Anthropic ---
anthropic.api.key=sk-ant-...
anthropic.version=2023-06-01

# --- Amazon Bedrock Mantle ---
bedrock.region=eu-north-1
bedrock.api.key=bedrock-api-...

# --- shared ---
# a bare name works for both providers; pick one your Bedrock account can use
claude.model=claude-haiku-4-5
```

When `llm.provider=bedrock`, zsmith derives:

- **endpoint** → `https://bedrock-mantle.<region>.api.aws/anthropic/v1/messages`
- **anthropic-version** → `2023-06-01` (override with `anthropic.version` if needed)
- **API key** → `bedrock.api.key`, falling back to `anthropic.api.key` when unset
- **project header** → `bedrock.project.id`, mapped to whichever header the active wire accepts: `anthropic-workspace-id` on the Messages route, `openai-project` on the Chat Completions route (see below)
- **model prefix** → a **bare** `claude.model` gets the `anthropic.` prefix, so `claude.model=claude-haiku-4-5` resolves to `anthropic.claude-haiku-4-5`

The same bare `claude.model` therefore works under both providers: used as-is for native Anthropic, `anthropic.`-prefixed under Bedrock. An id that already contains a `.` (e.g. `anthropic.claude-haiku-4-5`) is used verbatim. The 529→fallback retry is Anthropic-specific and does not apply to Bedrock model ids.

> **Pick a model your account can use.** Bedrock returns `403 … is not available for this account` for models you have not been granted. List/enable models in the Bedrock console; your account's available Anthropic models determine valid `claude.model` values. See the [Bedrock Mantle docs](https://docs.aws.amazon.com/bedrock/latest/userguide/bedrock-mantle.html) for regions and the [endpoints reference](https://docs.aws.amazon.com/bedrock/latest/userguide/endpoints.html).

##### OpenAI-compatible models (NVIDIA Nemotron)

Bedrock Mantle also serves **non-Anthropic** models, such as [NVIDIA Nemotron Super 3 120B](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-nvidia-nemotron-super-3-120b.html), over its **OpenAI-compatible Chat Completions** route (`/v1/chat/completions`) rather than the Anthropic Messages route. zsmith detects this from the model id and switches wire format automatically, still under `llm.provider=bedrock`, with no extra provider:

```properties
llm.provider=bedrock

# pick a region that offers the model (see model card)
bedrock.region=eu-west-1

bedrock.api.key=bedrock-api-...

# the id carries a '.', so it is used verbatim, with no anthropic. prefix
claude.model=nvidia.nemotron-super-3-120b
```

For such models zsmith derives:

- **endpoint** → `https://bedrock-mantle.<region>.api.aws/v1/chat/completions` (not `/anthropic/v1/messages`)
- **auth** → `Authorization: Bearer <bedrock.api.key>`
- **project header** → `openai-project` (this route **rejects** `anthropic-workspace-id`), sourced from `openai.project` or `bedrock.project.id`
- **request/response** → translated to and from the OpenAI Chat Completions shape, so the Agent loop still sees Anthropic-shaped content blocks and `tool_use`

> **One project id covers both wires.** Set `bedrock.project.id` once and zsmith emits the header the active route accepts (`anthropic-workspace-id` for Anthropic models, `openai-project` for OpenAI-compatible ones like Nemotron), so flipping `claude.model` needs no other change. The wire-native keys `anthropic.workspace.id` / `openai.project` still override it when set. (Setting `anthropic.workspace.id` while running a Nemotron model is what triggers Bedrock's `The anthropic-workspace-id header is not supported for this API format` error; use `bedrock.project.id` instead.)

> **`bedrock.project.id` applies only while `llm.provider=bedrock`.** A global `bedrock.project.id` in `~/.zsmith/app.properties` outlives an agent that switches back with `llm.provider=claude`, so it is deliberately ignored off Bedrock — a Bedrock project id sent to `api.anthropic.com` answers `400 … anthropic-workspace-id header must be a valid workspace ID`. Set `anthropic.workspace.id` when the native API really should carry a workspace.

> **Regions are limited and change over time.** This model is offered only in specific regions, and a region that works today may not be the one in your existing Bedrock config. If you get a "model isn't supported"/availability error, check the current regions on the [model card](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-nvidia-nemotron-super-3-120b.html) and set `bedrock.region` accordingly.

##### Amazon Ergo-1.0 (bedrock-runtime)

[Amazon Ergo-1.0](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-amazon-ergo-1-0.html) is Amazon's open-weight coding model. It also speaks Chat Completions, but it is offered through **cross-Region inference profiles only** (`global.amazon.ergo-1.0`, `us.amazon.ergo-1.0`), and those are routed by the `bedrock-runtime` endpoint, not by `bedrock-mantle`. zsmith knows this from the model id and switches host, path, and profile on its own, still under `llm.provider=bedrock`:

```properties
llm.provider=bedrock

# any commercial region: the global profile routes from all of them
bedrock.region=eu-central-1

bedrock.api.key=bedrock-api-...

# sent as global.amazon.ergo-1.0; configure us.amazon.ergo-1.0 for US-only routing
claude.model=amazon.ergo-1.0

# the model always reasons; low | medium | high | xhigh | max, sent as reasoning_effort
claude.effort=medium
```

For this model zsmith derives:

- **endpoint** → `https://bedrock-runtime.<region>.amazonaws.com/openai/v1/chat/completions`
- **model** → a bare `amazon.ergo-1.0` is sent as `global.amazon.ergo-1.0`; a name that already carries a profile (`us.amazon.ergo-1.0`) is sent as given, and both still select the catalog entry
- **effort** → `claude.effort` goes out as `reasoning_effort`; temperature and the forced first tool call are left off the wire, since Bedrock does not document them for the model
- **output** → up to 32,000 tokens per response; Bedrock reserves the full limit against the account quota on every request, and the model needs at least 8,192 because reasoning counts against it
- **auth and project header** → as for Nemotron: `Authorization: Bearer <bedrock.api.key>`, `openai-project` from `bedrock.project.id`

The IAM identity behind the API key needs `bedrock:InvokeModel` on both inference profiles and on the foundation model; see [Use Amazon Ergo-1.0 with coding tools](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-amazon-ergo-1-0-coding-tools.html) for the policy. A `400 Invocation of model ID amazon.ergo-1.0 with in-region isn't supported` means the bare id reached Bedrock, which happens only with an uncatalogued spelling; `403 AccessDeniedException` means the policy is missing.

#### OpenAI endpoint

By default, requests go to `https://api.openai.com/v1/chat/completions`. Configurable knobs:

```properties
# every value below is the default; all of them are optional.
# a blank api key omits the Authorization header, which local servers usually want
openai.api.key=sk-...
openai.model=gpt-4o
openai.max.tokens=4096
openai.scheme=https
openai.host=api.openai.com
# unset uses the scheme default port
openai.port=
```

The OpenAI client has no fallback model. Unlike Claude's 529→fallback retry, OpenAI errors propagate directly.

To point at a local Ollama server:

```properties
llm.provider=openai
openai.host=localhost
openai.port=11434
openai.scheme=http
openai.model=llama3.1
```

LM Studio (default port 1234), llama.cpp `--api`, and vLLM expose the same Chat Completions shape and work identically.

#### LightMetal (embedded local inference)

[LightMetal](https://github.com/AdamBien/lightmetal) is a Java 25 GGUF runner that talks to Apple Silicon's Metal via the Foreign Function & Memory API. zsmith reaches it via the `UnaryOperator<String>` SPI (`lm.generation.boundary.LightMetalChat`), so the only compile-time dependency is `java.base`. Drop `lightmetal.jar` on the classpath at runtime and the provider is **auto-selected**, overruling `llm.provider` whatever it is set to, unless a [decider model](#decisions-with-a-strands-decider) is configured. The classpath is the explicit signal; no extra config is needed. The GGUF is loaded once on the first call and reused for every subsequent turn.

```properties
# optional, overrides lightmetal's own config
lightmetal.model=/abs/path/to/model.gguf

# optional, defaults to 4096
lightmetal.max.tokens=4096
```

`lightmetal.model` is **optional** in zsmith. When unset, zsmith omits `model` from the request payload entirely; lightmetal then sources it from its own eager-loaded `~/.lightmetal/app.properties` (or `-Dmodel=...`). So a user who already runs `lmprompt`/`lmserve` against a configured `~/.lightmetal/app.properties` needs zero zsmith-side model config. Set `lightmetal.model` in zsmith only when you want one agent to override the lightmetal-wide default.

LightMetal natively understands Anthropic-shaped `tools` and emits `tool_use` content blocks, so the Agent loop works the same as with Claude. Run agent scripts with `--enable-native-access=ALL-UNNAMED` so the FFM call into `libllama.dylib` is allowed:

```java
#!/usr/bin/java --class-path=zbo/zsmith.jar:lightmetal.jar --enable-native-access=ALL-UNNAMED --source 25
```

##### Decisions with a Strands Decider

The same jar also runs [Strands Decider](https://github.com/AdamBien/lightmetal#strands-decider) models in-process: typed questions about a text, answered in one pass with a probability or a confidence and no token generation. `Decider` reaches lightmetal's `lm.decision.boundary.LightMetalDecision` provider through the `Function<String, String>` SPI, again without compiling against lightmetal.

```java
var decider = Decider.configured();
var decision = decider.decide("Help! My payouts have been failing for 3 days.",
        Question.noul("urgent", "Does this convey urgency?"),
        Question.choice("team", "Which team should handle this?",
                Map.of("billing", "payments, payouts", "technical", "bugs, outages")),
        Question.score("anger", "How frustrated is the writer?", "calm", "frustrated", "furious"));

// or let the agent's model ask the questions
agent.withTools(decider.tool());
```

```properties
# optional, names the decider GGUF inside lightmetal's models directory
lightmetal.decider.model=strands-decider-12B-gemma4-v2-2611-Q8_0.gguf
```

With `lightmetal.decider.model` set, `lightmetal.jar` no longer auto-selects lightmetal chat: the agent loop runs on `llm.provider` (Claude by default), because the jar is then on the classpath for the decider. Unset, lightmetal's own `model` setting names the decider and the auto-selection stays as described above. Invalid requests are rejected by lightmetal; `decide` fails with its message, and the `decide` tool answers it as text so the model can correct its questions.

To run both the agent loop and the decisions on lightmetal, configure it as the provider and name both models. Each stays loaded, so both must fit in memory:

```properties
llm.provider=lightmetal
lightmetal.model=/abs/path/to/model.gguf
lightmetal.decider.model=strands-decider-12B-gemma4-v2-2611-Q8_0.gguf
```

Name both, because either one falls back to lightmetal's own `model` setting. This needs a `lightmetal.jar` whose chat and decision providers may share a process; check [lightmetal's README](https://github.com/AdamBien/lightmetal#strands-decider) for what is tested on Metal.

For benchmarking or remote inference you can also point the **Claude** client at LightMetal's HTTP server (`-serve` mode); its `/v1/messages` endpoint is byte-compatible with Anthropic's:

```properties
llm.provider=claude
claude.scheme=http
claude.host=localhost
claude.port=8080
```

## Running the Examples

```bash
zb.sh
java -cp zbo/zsmith.jar src/test/java/airhacks/zsmith/MeetingPlannerExample.java
```

```bash
java -cp zbo/zsmith.jar src/test/java/airhacks/zsmith/UserConfirmationExample.java
```

```bash
java -cp zbo/zsmith.jar src/test/java/airhacks/zsmith/EpisodicMemoryExample.java
```

```bash
java -cp zbo/zsmith.jar src/test/java/airhacks/zsmith/SkillsExample.java
```

## Java Script Usage

zsmith agents can run as standalone Java scripts using source-file mode, with no build tool and no compilation step:

```bash
./src/test/java/airhacks/zsmith/userConfirmationExample
```

The script uses a shebang to reference `zbo/zsmith.jar` directly, so build first with `zb.sh`. Example script:

```java
#!/usr/bin/java --class-path=../../../../../zbo/zsmith.jar --source 25

// Requires zbo/zsmith.jar, build first with: zb.sh

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.tools.boundary.Tools;

void main() {

        var agent = new Agent()
                .withSystemPrompt("""
                        You are a helpful assistant with access to tools.
                        Use the user_confirmation tool to ask the user yes/no questions before proceeding with actions.
                        Be concise in your responses.
                        """)
                .withTool(Tools.USER_CONFIRMATION);

        Log.agent("Agent initialized with user_confirmation tool");

        var question = "I want to create a HelloWorld.java example. Can you help?";
        Log.prompt("User: " + question);

        var response = agent.chat(question);
        Log.answer("Agent: " + response);

}
```

No package declaration, no class wrapper: Java 25 implicit classes keep the script minimal. Install system-wide by copying the jar and script to a PATH directory, adjusting the `--class-path` accordingly.

A minimal calculator agent, see [`examples/calculator`](examples/calculator):

```java
#!/usr/bin/java --class-path=../zsmith/zbo/zsmith.jar  --source 25

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.tools.boundary.Tools;

void main() {

var calculator = new Agent("calculator", """
        You are a calculator assistant.
        1. Ask the user for a math expression.
        2. Use the calculator tool to evaluate it.
        3. Show the result to the user.
        4. Loop until the user types 'quit'.
        """)
        .withTools(Tools.USER_QUESTION, Tools.USER_MESSAGE, Tools.CALCULATOR);

calculator.act();
}
```

Run it directly:

```bash
./examples/calculator
```

A file-driven variant ([`examples/fileCalculator`](examples/fileCalculator)) asks the user for input and output paths, reads a math expression from the input file, evaluates it, and writes the numeric result to the output file. Its shebang also lists `lightmetal.jar` on the classpath:

```java
#!/usr/bin/java --class-path=../zsmith/zbo/zsmith.jar:../../lightmetal/zbo/lightmetal.jar --enable-native-access=ALL-UNNAMED --source 25
```

The `../../lightmetal/zbo/lightmetal.jar` entry is **optional**. Drop it (and `--enable-native-access`) to run against Claude. Keep it to auto-select [LightMetal](#lightmetal-embedded-local-inference) for fully on-device inference. No other config change is required, just set `lightmetal.model`.

An inline-tool variant ([`examples/currentDate`](examples/currentDate)) defines its tools directly in the script via `Tool.of(...)` instead of pulling them from the `Tools` enum:

```java
#!/usr/bin/java --class-path=../zsmith/zbo/zsmith.jar  --source 25

import java.time.LocalDate;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.tools.boundary.Tool;

void main() {

var currentDate = Tool.of(
        "current_date",
        "Returns the current date in ISO format (yyyy-MM-dd).",
        _ -> LocalDate.now().toString());

var printMessage = Tool.of(
        "print_user_message",
        "Prints a message to the user's console.",
        Tool.schema(Tool.Prop.string(PrintField.message, "The message to print to the user")),
        input -> {
            IO.println(input.getString("message"));
            return "Message printed to user";
        });

var agent = new Agent("current-date", """
1. Use the current_date tool to obtain today's date.
2. Use the print_user_message tool to print the date to the user.
""")
.withTools(currentDate, printMessage);

agent.act();
}

enum PrintField { message }
```

Run it directly:

```bash
./examples/currentDate
```

`Tool.of(...)` is the inline counterpart to implementing the `Tool` interface, useful when a tool is small enough to live next to the agent that uses it. Two overloads are available:

- `Tool.of(name, description, schema, fn)`: full form with an explicit input schema (use `Tool.schema(...)` to declare parameters).
- `Tool.of(name, description, fn)`: short form for parameter-less tools; the input schema defaults to `Tool.emptySchema()`.

A tool that returns a problem as text instead of throwing should open that text with `Error:`. The model reads either; the recording counts the call as failed only with the prefix.

### JFR Configuration

zsmith emits JDK Flight Recorder events for every run's harness and rating, agent turn, LLM API call, tool invocation, sub-agent dispatch, skill load, and memory access, all under the `zsmith` category.

The simplest way to record them is configuration: no launcher flag, and it travels with the agent when the script is copied:

```properties
jfr.enabled=true
```

The recording starts when an agent begins its first `chat`/`act` and is written to `~/.zsmith/[agentName]/recordings/[agentName]-[pid].jfr` when the JVM exits. Off by default: a recording is the whole run on disk. If the JVM is *already* recording, because you passed the flag below, zsmith leaves that recording alone rather than starting a second one.

Alternatively, add `-XX:StartFlightRecording` to the shebang. This starts earlier, so it also captures JVM startup:

```java
#!/usr/bin/java -XX:StartFlightRecording=filename=calculator.jfr,dumponexit=true,settings=profile --class-path=../zsmith/zbo/zsmith.jar --source 25
```

Open `calculator.jfr` in JDK Mission Control and filter the event browser by category `zsmith` to see:

| Event | Category | What it captures |
|-------|----------|------------------|
| `airhacks.zsmith.agent.Turn` | `zsmith / agent` | One iteration of the chat loop with stop reason and tool counts |
| `airhacks.zsmith.agent.Harness` | `zsmith / agent` | What a run ran on: version, provider, model settings, iteration limit, and hashes of instructions, tools and skills |
| `airhacks.zsmith.agent.Prompt` | `zsmith / agent` | System prompt and user message a run started with. **Off by default** |
| `airhacks.zsmith.agent.Rating` | `zsmith / agent` | Whether a run did its task, as rated by the script |
| `airhacks.zsmith.claude.APICall` | `zsmith / claude` | HTTP call to the Anthropic Messages API with token usage, attempt number, and status or failure type |
| `airhacks.zsmith.openai.APICall` | `zsmith / openai` | HTTP call to the OpenAI Chat Completions API with token usage, and status or failure type |
| `airhacks.zsmith.lightmetal.APICall` | `zsmith / lightmetal` | In-process GGUF generation call with token usage |
| `airhacks.zsmith.fm.APICall` | `zsmith / fm` | HTTP call to the local server of the on-device Apple Foundation Model with token usage |
| `airhacks.zsmith.decider.Decision` | `zsmith / decider` | In-process decision by a Strands Decider model with token usage and elapsed time |
| `airhacks.zsmith.tools.Invocation` | `zsmith / tools` | Single tool execution with outcome (`success`, `error`, `reported_error`, `denied`, `not_available`), result size, and failure type |
| `airhacks.zsmith.tools.InvocationParameters` | `zsmith / tools` | Parameters of a single tool execution as JSON, with its outcome and failure type. **Off by default** |
| `airhacks.zsmith.agent.Dispatch` | `zsmith / agent` | Delegation to a sub-agent with outcome: `success`, or why the sub-agent ended without a finished answer |
| `airhacks.zsmith.skills.Load` | `zsmith / skills` | Skill read from disk during `SkillStore` init |
| `airhacks.zsmith.memory.Access` | `zsmith / memory` | Read or write of a persistent memory store |

For a focused recording, pass a custom `.jfc` file enabling only the `airhacks.zsmith.*` events via `settings=zsmith.jfc`.

### Prompts and Tool Parameters

`agent.Prompt` and `tools.InvocationParameters` record content, so both stay off until asked for. In a recording zsmith starts itself, a second property adds them:

```properties
jfr.enabled=true
jfr.content.enabled=true
```

In a recording you start with the JVM flag, the property has no effect. Switch the events on in the flag instead; the `+` is required:

```
-XX:StartFlightRecording=filename=calculator.jfr,settings=profile,+airhacks.zsmith.agent.Prompt#enabled=true,+airhacks.zsmith.tools.InvocationParameters#enabled=true
```

Or in a running agent, without a restart, here only for tool calls that take one second or longer:

```
jcmd <pid> JFR.start name=content settings=none '+airhacks.zsmith.tools.InvocationParameters#enabled=true' '+airhacks.zsmith.tools.InvocationParameters#threshold=1s' filename=content.jfr
jcmd <pid> JFR.stop name=content
jfr print --events Prompt,InvocationParameters content.jfr
```

- **The recording then holds content, unmasked:** whatever the user typed, recalled memories in the system prompt, and everything the model passes to a tool, including the text of files it writes.
- `Prompt` is emitted once per run, before the first turn, with the system prompt as sent to the model. A sub-agent emits its own, with the task it was given as the user message.
- `InvocationParameters` is also emitted for refused calls. Its `toolUseId` joins it to the `Invocation` event.
- Answers and tool results are never recorded; they are in the [transcript](#transcripts).
- While one recording has these events on, every other recording of the same process receives them too.

### Correlation

Every event of one `chat` or `act` invocation carries the same `runId`, so the recording can be grouped instead of guessed at. A tool call issued in parallel runs on its own virtual thread, which makes timestamps and thread ids useless for the job. `Turn` events also carry `iteration`, `depth`, and `parentRunId`, so a delegated run points back at the run that delegated to it and the sub-agent tree can be reconstructed. Their `sessionId` groups the runs of one conversation: it is the `runId` of the run that opened it. `Invocation` events carry the model's own `toolUseId`, which ties the event to the exact content block that requested it.

Filter by `runId` in JDK Mission Control to see one conversation end to end, or read it in code:

```java
var reports = EventLog.replay(Path.of("calculator.jfr"));
reports.values().stream()
        .filter(RunReport::incomplete)
        .forEach(report -> IO.println(report.summary()));
```

`EventLog.replay(Path)` reads a finished recording whole, which is what you want for anything whose number gets compared against another run's. `EventLog.live()` consumes this JVM's events as they are flushed. Start it *before* constructing the agent it should observe, since events committed before the stream is running are never delivered, and a flush interval sits between a commit and the stream seeing it.

By default the events carry no content: no prompts, no tool inputs, no error messages. The two that do are [off until asked for](#prompts-and-tool-parameters). JFR interns strings per chunk, so verbatim payloads would neither deduplicate nor stay small, and a `.jfr` is an artifact people hand around with no redaction stage. What the stream gives you is which run to look at; what happened in it lives in the transcript.

### Diagnosing a Run

`EventLog.replay` says what a run cost. `RunDiagnostics` says whether that was avoidable:

```java
RunDiagnostics.diagnose(Path.of("airhacksfm-93248.jfr"))
        .forEach(finding -> IO.println(finding.line()));
```

Every rule is arithmetic over recorded fields — no model reads the recording. The findings:

| Finding | What it means |
|---------|---------------|
| `cache-expired` | A call read nothing from cache and re-created a significant prefix at write price. A run's *first* call never counts: it reads nothing from cache by definition, which is what separates a real expiry from a sub-agent starting cold. |
| `idle-gap` | The run's own calls were spaced further apart than the prompt cache lives — the cause of which `cache-expired` is the effect. Names the tool that filled the stretch, where one did: a question nobody answered and a sub-agent still working are the same gap and not the same problem. Judged against the cache TTL the call before the gap recorded (`cacheTtlSeconds` on `claude.APICall`); a recording without it is judged against the 5-minute default, and the finding says so. |
| `context-carried` | What each tool left in the conversation, summed per tool and ranked by bytes times the turns that carried them. Judged on the carry, not on any one result: the largest single result is routinely not the largest cost. |
| `batching` | How many tool calls the run got out of each turn that asked for any. Counted per turn, never by how the tools executed — concurrency is a property `Tool.parallel()` declares, so a run using only sequential tools has serialized nothing. |
| `api-failures` | Calls to the model that were answered with an error or not at all, keyed by HTTP status (`http_500`) or failure type (`HttpTimeoutException`). A recording without a single call is a `NOTE`, never a `PASS`. |
| `retries` | Calls that were repeated. |
| `tool-failures` | Tool calls that failed or were refused, keyed by what went wrong. `reported_error` is a tool that returned a text opening with `Error:` instead of throwing. |
| `truncated`, `refused` | The last answer was cut off (`max_tokens`, `model_context_window_exceeded`) or the model refused (`refusal`). |
| `incomplete` | The run never reached a terminal turn. |
| `subagent-cost` | What a delegated run spent, reported against the child and never added to the parent. |

Findings are graded `WARNING`, `NOTE` or `PASS`. A healthy run reports its passes rather than
staying silent — an empty report cannot be told apart from an unchecked one. Each finding carries
the measurements its verdict rests on, so it can be argued with rather than believed.

[`runAnalyzer`](runAnalyzer), at the repository root beside `zsinstall`, prints the whole thing for a `.jfr`:

```sh
./runAnalyzer ~/.zsmith/airhacksfm/recordings/airhacksfm-93248.jfr
```

```
run d595382d-12cf-464a-8ddf-0b5fc98ec35f
  WARNING cache-expired          the prefix was re-created at write price instead of read from cache — turn 6 read 0 cached tokens and wrote 68789 after 16m 23s waiting on user_question
  NOTE    idle-gap               the run was blocked longer than the prompt cache lives — 16m 23s waiting on user_question between turn 5 and turn 6, cache TTL is 5m 00s
  NOTE    context-carried        recall_memory carried 1348 KB through the run — 3 calls totalling 81211 bytes, longest carried 17 turns
  PASS    api-failures           every API call was answered — 18 calls
  PASS    retries                no API call was repeated — 18 calls, 0 retries
```

What a run *should* have done in any sense a threshold cannot express stays out: that needs the
conversation, which lives in the transcript stored under the same `runId`.

### Transcripts

Set `transcripts.enabled=true` to store each conversation under its `runId` in the agent's own database, next to its memories and improvement backlog:

```properties
# ~/.zsmith/app.properties
transcripts.enabled=true
```

Off by default: this writes whole conversations to disk. Records are browsable XHTML pages under `~/.zsmith/[agentName]/memory/transcripts/`, and readable in code through `TranscriptLog.forAgent(name).read(runId)`. The transcript of a delegated run names the run that delegated to it as `parentRunId`; that transcript is in the database of the delegating agent.

Each `chat` is a run of its own and stores the conversation up to that point, so later transcripts repeat the earlier ones. The runs of one conversation share a `sessionId`, the `runId` of its first run; clearing the memory opens a new session. A served agent opens one per HTTP session. The `X-Session-Id` itself is not recorded, because whoever knows it can continue the conversation.

### Harness

Every run records the harness it ran on, so runs before and after a change can be told apart. Two runs with the same `harnessId` had the same zsmith version, provider, model settings, iteration limit, instructions, tool definitions and loadable skills. The `Harness` event also carries a hash per part, which shows *what* changed:

```bash
jfr print --events airhacks.zsmith.agent.Harness ~/.zsmith/airhacksfm/recordings/airhacksfm-93248.jfr
```

With `transcripts.enabled=true` each transcript names its harness, and the full text is stored once per harness under `~/.zsmith/[agentName]/memory/harnesses/`, readable through `TranscriptLog.forAgent(name).harness(harnessId)`.

Recalled memories are not part of the instructions hash: an agent that remembers something new still runs on the same harness. Two changes go unnoticed: the code of a tool whose name, description and schema stay the same, and tool permissions.

### Rating

A run that ends with `end_turn` only says that the model stopped, not that its answer was right. The script knows, or can ask, so it rates the agent's latest run:

```java
var answer = calculator.chat("What is 42 * 17?");
calculator.rate(answer.contains("714"), "expected 714");
```

This emits a `Rating` event under the run's `runId`. With `transcripts.enabled=true` the rating and its reason are also added to the transcript; the reason never reaches the recording. Rating a run again replaces the earlier rating, and a run nobody rated stays unrated.

Together with the `Harness` event this shows whether a change made an agent better: compare the ratings of the runs before and after it. Runs of [served sessions](#serving-over-http) cannot be rated yet.

## Serving over HTTP

`withHttpServer(port)` serves an agent to network clients; `withConsole(port)` does the same and adds the [web console](#web-console) UI on the same port. Each session gets its own agent clone with its own conversation memory; tools and configuration are shared:

```java
var assistant = new Agent("assistant", "You are a helpful assistant.")
        .withAllTools()
        .withEpisodicMemory()
        .withSkills();

assistant.withHttpServer(8080);
```

| Call | Body | Answer |
|------|------|--------|
| `POST /chat` | the message, as plain text | the agent's answer as plain text; an empty message is refused with `400` |
| `POST /act` | an optional seed, as plain text | the agent's answer; without a seed the conversation runs from `go` |

```bash
curl -i -X POST -d "What is 42 * 17?" http://localhost:8080/chat
curl -X POST -H "X-Session-Id: <id from the first answer>" -d "And divided by 3?" http://localhost:8080/chat
```

- **Sessions.** A call without an `X-Session-Id` header starts a new session; every answer carries the header with the session it ran in. Send it back to continue the conversation.
- **Ordering.** Calls of one session run one after the other; calls of different sessions run at the same time.
- **Failures.** Anything but `POST` is answered with `405`, a failed conversation with `500` and the failure's message.

The server listens on every network interface and has no sign-in. An agent served this way runs its tools for whoever can reach the port, so serve it on a trusted network only, and keep `tools.permissions` in mind: a tool on `confirm` blocks on the server's console, which the HTTP caller cannot see.

[`examples/assistant`](examples/assistant) is a fully loaded served agent with the [web console](#web-console) switched on, [`examples/zschat`](examples/zschat) the terminal client for it (`/act`, `/session`, `/help`).

### Web Console

The jar ships a browser console for a served agent: one scrolling transcript and one prompt line, in the style of `zschat`. It is plain web standards (custom elements, ES modules, an import map), served by the agent itself from `META-INF/resources`, with no build step and no second process.

- **Input.** Enter sends the prompt's text to `/chat`. `/act [seed]` triggers the agent, `/session` shows the session id, `/new` forgets the session and empties the transcript, `/help` lists the commands. Arrow Up and Arrow Down recall earlier inputs.
- **Waiting.** While the agent works the console shows a busy line and accepts no second input. A failed call shows its status and text, an unreachable agent says so.
- **Per tab.** Session id, transcript and input history are kept for the life of the browser tab and survive a reload; a new tab starts a new session.
- **Answers.** Headings, paragraphs, bold, italic, inline code, fenced code blocks, lists, links and block quotes are rendered. Markup in an answer is shown as text and never run; a link opens in a new tab, and only for a web address.

The console is off unless the script switches it on. `withConsole(port)` serves it together with chat, with the same per-session clones as `withHttpServer`:

```java
assistant.withConsole(8080);
```

Then open `http://localhost:8080/`. `/chat` and `/act` behave the same with and without the console.

The console's browser tests are a [Playwright](https://playwright.dev) project in [`zsmith/tests`](zsmith/tests). They stub the agent and serve the files with any static server on port 3000 ([zws](https://github.com/AdamBien/zws) by default, override with `ZWS`), or run against a served agent via `BASE_URL`:

```bash
cd zsmith/tests
npm install && npx playwright install
npx playwright test
BASE_URL=http://localhost:8080 npx playwright test
```

## Benchmarks

The [`benchmarks/`](benchmarks/) directory holds executable agent benchmarks that score tool-calling behavior against seeded ground truth (no LLM judge) along orthogonal axes whose results can disagree. [`agentLoopBenchmark`](benchmarks/agentLoopBenchmark) drives an agent through a *pointer-chasing* chain (serial loop-following); [`agentParallelismBenchmark`](benchmarks/agentParallelismBenchmark) gives the agent independent lookups and measures whether it *batches* them into one turn or serializes them, the inverse axis; [`agentErrorRecoveryBenchmark`](benchmarks/agentErrorRecoveryBenchmark) injects transient tool failures into the chain and measures whether the agent *retries* or gives up, the robustness axis. Every run prints one normalized markdown table row (`Benchmark | Model | Size | Calls | Turns | Result`) that pastes directly into the results table in [`benchmarks/README.md`](benchmarks/README.md); see there for mechanisms and sweep usage.

## Skills

Skills are reusable prompt snippets stored as `SKILL.md` files. Each skill uses frontmatter for metadata:

```markdown
---
name: explain
description: Explains a concept using an analogy and a short example
---
When explaining a concept:

1. Start with a one-sentence definition
2. Give an everyday analogy
3. Show a minimal code example (if applicable)
4. End with one common misconception

Keep it under 10 sentences total.
```

Default skill resolution (each layer overrides the previous):

1. `~/.zsmith/skills/`: global skills
2. `~/.zsmith/[agentName]/skills/`: global agent-specific
3. `./skills/`: local project skills
4. `./[agentName]/skills/`: local agent-specific

Additional directories join the chain (lowest precedence, before layer 1) via the `skills.directories` configuration property: a comma-separated list where `~` expands to the user home. E.g. to reuse Claude Code skills:

```properties
# ~/.zsmith/app.properties
skills.directories=~/.claude/skills
```

```java
var agent = new Agent()
        .withSkills();
```

Custom skill directory:

```java
var agent = new Agent()
        .withSkills("path/to/skills");
```

Preselected skills: load only the named skills from the default resolution chain:

```java
var agent = new Agent("planner")
        .withSkillsNamed("explain", "summarize");
```

Skills not matching the given names are excluded from the catalog and from `load_skill`.

Eager skills: inline the full skill content into the system prompt at construction time instead of exposing the `load_skill` tool. Use this when a skill is not optional context but the agent's job description (e.g. review rules the model must always apply). Names resolve through the same chain as `withSkillsNamed`, including `skills.directories`; `withEagerSkills(SkillStore store)` accepts a custom store:

```java
var agent = new Agent("reviewer", "You review Java code.")
        .withEagerSkills("java-conventions");
```

## Episodic Memory

Agents store and recall information across conversations using `EpisodicMemoryStore`. Memories are classified by type (`user`, `feedback`, `project`, `reference`), and each one is persisted as its own XHTML page, so the memory folder is a browsable website: open `index.html` to read what an agent remembers, delete a page to make it forget.

```
~/.zsmith/planner/memory/
├── index.html                        # links the tables
└── episodes/
    ├── index.html                    # links the memories, oldest first
    ├── 2026-08-08-132706.html        # content, timestamp, type
    └── 2026-08-08-141902.html
```

Agent memory: the type decides the scope. What the agent learns about the *user* is written to the shared `~/.zsmith/memory`, because it is true whatever the task; `project`, `reference` and `feedback` stay in `~/.zsmith/[agentName]/memory`. Both scopes are read as one, so a second agent, or a subagent, knows the same person without inheriting the first agent's notes:

```java
var agent = new Agent("planner")
        .withEpisodicMemory();
```

Single scope: every memory, whatever its type, in the shared database:

```java
var agent = new Agent("planner")
        .withSharedEpisodicMemory();
```

Single scope at a custom location:

```java
var agent = new Agent()
        .withEpisodicMemory(new EpisodicMemoryStore(Path.of("custom-memory")));
```

Only `user` memories cross agents. An agent writing `project` notes straight to the shared database with `withSharedEpisodicMemory()` keeps them to itself.

Storing a memory the store already holds (same text, same type) is skipped, so a model repeating itself across turns does not crowd out the injection caps (`zsmith.memory.injected.per_type`, `zsmith.memory.injected.max_total`, applied across both scopes together).

Writes are atomic and per memory, so an interrupted write costs at most the memory being written, and two agents sharing a folder do not overwrite each other. An `episodic-memory.json` from an earlier release is imported on first start and moved aside as `episodic-memory.json.migrated`; repeated statements collapse into one and user memories move to the shared scope on the way in.

## Improvement Log

Opt-in. Adds a `report_improvement` tool with which the agent records where its own instructions fell short (the system prompt, a skill, or a tool description) as an `improvements` table next to its memories:

```java
var agent = new Agent("planner")
        .withEpisodicMemory()
        .withImprovementLog();
```

```
~/.zsmith/planner/memory/
├── index.html          # links both tables
├── episodes/
└── improvements/       # artifact, name, observation, trigger, suggestion, runs
```

A report records an incident rather than proposing a change. `observation` (what the instruction failed to say) and `trigger` (the input that exposed it) are required; `suggestion` is optional, because an agent never observes how a different instruction would have played out; it is a reliable witness and an unreliable designer of its own prompt. A report missing its trigger is refused, which is what keeps the table from filling with "the task went well". A gap is kept once: reporting it again adds the run to the `runs` of the kept report and changes nothing else.

`runs` leads from a gap to the conversations that show it, and its length says in how many runs the gap was met:

```java
ZCfg.loadBaseConfig("zsmith"); // only in a script that creates no Agent
var transcripts = TranscriptLog.forAgent("planner");
for (var gap : ImprovementLog.forAgent("planner").all()) {
    IO.println("%d runs: %s".formatted(gap.runs().size(), gap.headline()));
    for (var run : gap.runs()) {
        transcripts.read(run).ifPresent(transcript -> IO.println(transcript.conversation()));
    }
}
```

Only runs with `transcripts.enabled=true` have a conversation to read. A gap found by dreaming names the runs it was found in as well. Dreaming reads the instructions, tool definitions and skills of the latest run, how each run ended and how it was [rated](#rating), so it proposes only what the current instructions leave out.

Nothing written here reaches the agent. The log is read and applied by a human: an agent that edits its own `system.prompt` has no oversight, and a bad edit changes the behaviour that would justify the next one.

Keep it off for agents in steady use: a tool definition ships with every request, and one that fires rarely still costs its description on every turn while diluting selection across the others.

## Subagents

Agents can delegate tasks to other agents via `withSubAgent()`. The child agent becomes a callable tool (`delegate_to_<name>`).

By default, multiple `withSubAgent()` invocations run in parallel, but the **first successful run of each subagent is forced sequential** so that any `confirm`-level tool permission prompts appear cleanly one at a time on stdout/stdin instead of colliding across virtual threads. Once a subagent has completed once, a marker is written to `~/.zsmith/<subAgentName>/.first_run_completed` and subsequent runs fan out in parallel. Use `withSequentialSubAgent()` to opt out of parallelism entirely; delete the marker file to force another sequential warm-up.

Tools of one turn that are not parallel-capable run in order on the calling thread while the parallel ones work. A `user_question` asked in the same turn as a delegation is answered while the subagent is still working, and the turn ends when both are done. Questions are asked one at a time: a second prompt waits until the first is answered.

A delegation returns everything the subagent wrote while working on it, in order, and not only its closing reply. A subagent that writes its result in the same turn as a tool call considers it delivered, and its closing turn is a recap. The subagent keeps its conversation between delegations; a later delegation returns only what was written for it.

Podcast transcription example: the coordinator asks for the transcript path, reads the file, delegates link verification, stores guests and links in memory, and copies the result to the clipboard:

```java
var linkChecker = new Agent("link_checker", """
        You verify URLs. For each URL given, use the check_link tool
        to confirm it is reachable. Return a markdown status list.
        """)
        .withTool(Tools.LINK_CHECKER);

var transcriber = new Agent("transcriber", """
        You process podcast transcriptions.
        1. Ask the user for the transcript file path.
        2. Read the transcript.
        3. Extract all guest names and URLs mentioned.
        4. Delegate link verification to the link_checker agent.
        5. Store guests and verified links in memory.
        6. Write a summary with link status annotations to the clipboard.
        """)
        .withTools(Tools.USER_QUESTION, Tools.READ_ANY_FILE, Tools.WRITE_CLIPBOARD)
        .withSubAgent(linkChecker)
        .withEpisodicMemory();

var response = transcriber.act();
```

As a standalone Java script with shebang:

```java
#!/usr/bin/java --class-path=zbo/zsmith.jar --source 25

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.tools.boundary.Tools;

void main() {

        var linkChecker = new Agent("link_checker", """
                You verify URLs. For each URL given, use the check_link tool
                to confirm it is reachable. Return a markdown status list.
                """)
                .withTool(Tools.LINK_CHECKER);

        var transcriber = new Agent("transcriber", """
                You process podcast transcriptions.
                1. Ask the user for the transcript file path.
                2. Read the transcript.
                3. Extract all guest names and URLs mentioned.
                4. Delegate link verification to the link_checker agent.
                5. Store guests and verified links in memory.
                6. Write a summary with link status annotations to the clipboard.
                """)
                .withTools(Tools.USER_QUESTION, Tools.READ_ANY_FILE, Tools.WRITE_CLIPBOARD)
                .withSubAgent(linkChecker)
                .withEpisodicMemory();

        transcriber.act();
}
```

Custom tool name, description, and max delegation depth:

```java
var agent = new Agent("coordinator")
        .withTool(new SubAgentTool(linkChecker, "verify_links",
                "Verifies all URLs in the given text", 2));
```

## Built-in Tools

| Tool | Name | Description |
|------|------|-------------|
| `CalculatorTool` | `calculator` | Performs basic arithmetic operations: add, subtract, multiply, divide |
| `CurrentTimeTool` | `current_time` | Returns the current date and time |
| `ReadClipboardTool` | `read_clipboard` | Reads text content from the system clipboard |
| `WriteClipboardTool` | `write_clipboard` | Writes text content to the system clipboard |
| `ReadFileTool` | `read_file` | Reads the contents of a file within the sandbox directory |
| `WriteFileTool` | `write_file` | Writes content to a file within the sandbox directory |
| `ListFilesTool` | `list_files` | Lists all files within the sandbox directory |
| `ListFilesEndingTool` | `list_files_ending` | Lists all files within the sandbox directory whose names end with a given suffix |
| `SearchFilesTool` | `search_files` | Searches sandbox file contents for a regular expression; returns `path:line: text` matches like `grep -n`, optionally filtered by file suffix |
| `EditFileTool` | `edit_file` | Replaces an exact, verbatim occurrence of one string with another in a sandboxed file |
| `FindFilesTool` | `find_files` | Lists sandboxed files whose name or relative path matches a glob pattern |
| `ReadAnyFileTool` | `read_any_file` | Reads a file from any location on the filesystem (**not sandboxed**) |
| `WriteAnyFileTool` | `write_any_file` | Writes a file at any absolute path, overwriting or appending (**not sandboxed**) |
| `LinkCheckerTool` | `check_link` | Verifies a URL is reachable; returns status code, final URL after redirects, and content type |
| `FetchUrlTool` | `fetch_url` | Fetches a URL with a browser User-Agent and returns status, content type, and up to 20000 chars of the body. The optional `limit` input shortens the body for one call, `fetch.body.limit` for every call of an agent; a fetched body is re-sent with every later turn |
| `UserConfirmationTool` | `user_confirmation` | Asks the user a yes/no question and returns the answer |
| `UserQuestionTool` | `user_question` | Asks the user a question and returns the typed answer |
| `UserMessageTool` | `user_message` | Presents a message to the user |
| `StoreMemoryTool` | `store_memory` | Stores an episode in long-term memory for future recall |
| `RecallMemoryTool` | `recall_memory` | Recalls past memories, optionally filtered by type or limited to recent entries |
| `LoadSkillTool` | `load_skill` | Loads a skill by name (added automatically with `withSkills()`) |
| `ExecuteScriptTool` | `execute_script` | Executes a script and returns its output |
| `Decider.tool()` | `decide` | Answers typed questions (`noul`, `choice`, `score`) about a text with a local [Strands Decider](#decisions-with-a-strands-decider) model; not part of the `Tools` enum, add it with `withTools(decider.tool())` |
| `LaunchAppTool` | *(config-driven)* | Launches an external application with arguments (name, description, command from config or constructor) |

## Custom Tools

Implement the `Tool` interface. Use `Tool.Prop` with an enum for type-safe field names and `Tool.schema()` to define the input schema:

```java
public class MyTool implements Tool {

    enum Field { param, count }

    public String toolName() {
        return "my_tool";
    }

    public String description() {
        return "Does something useful";
    }

    public String inputSchema() {
        return Tool.schema(
            Prop.string(Field.param, "Parameter description"),
            Prop.integer(Field.count, "How many times").optional()
        );
    }

    public String execute(JSONObject input) {
        return "Result: " + input.getString(Field.param.name());
    }
}
```

Available `Prop` types: `string`, `stringEnum` (with allowed values), `number`, `integer`. Any prop can be marked `.optional()`.

---

architecture by [bce.design](https://bce.design) | built by [zb](https://github.com/AdamBien/zb) | tested by [zunit](https://github.com/AdamBien/zunit) | skill provided by: [airails](https://airails.dev) | powered by [airhacks.live](https://airhacks.live)
