# zsmith Examples

Runnable, single-file Java 25 agents built with [zsmith](../zsmith). Each file is an executable shebang script — make it executable and run it directly:

```sh
chmod +x helloWorld
./helloWorld
```

All examples expect `zsmith.jar` and `lightmetal.jar` on the classpath (resolved relative to `../zsmith/zbo`). With `lightmetal.jar` present, the agent talks to LightMetal in-process — same JVM, same heap, no HTTP.

## Examples

| Example | What it demonstrates |
| --- | --- |
| [`helloWorld`](helloWorld) | The minimal agent — a system prompt and a single `act()` call, result printed to stdout. |
| [`calculator`](calculator) | Built-in tools (`USER_QUESTION`, `USER_MESSAGE`, `CALCULATOR`) driving an interactive question → evaluate → answer loop. |
| [`currentDate`](currentDate) | Defining custom tools inline with `Tool.of(...)`, including one with a typed input schema. |
| [`xmasWishes`](xmasWishes) | A custom tool declared as a record (`RecordTool`, `@Describe`) — asks for your Java version, reads the features of that release from [openjdk.org](https://openjdk.org/projects/jdk/), and turns them into funny xmas wishes. |
| [`naughtyOrNice`](naughtyOrNice) | A local decision model called from code (`Decider.decide(...)` with typed `Question`s) — reads a Java source file and lets a [Strands Decider](../README.md#decisions-with-a-strands-decider) judge whether its developer was nice (lean, KISS, YAGNI, no external dependencies) or naughty (overengineered); the agent delivers the verdict with a present or coal. Needs the decider GGUF named in the script's first line. |
| [`fileCalculator`](fileCalculator) | File I/O tools (`READ_ANY_FILE`, `WRITE_ANY_FILE`) — read an expression from a file, compute, write the result back. |
| [`transcriber`](transcriber) | Sub-agent delegation (`withSubAgent`) plus persistent episodic memory (`withEpisodicMemory`) over a podcast-transcript workflow. |
| [`linkTitler`](linkTitler) | A delegating agent that hands each URL to a `link_labeler` sub-agent, keeping fetched page content out of the parent's context. Reads/writes the clipboard. |
| [`javaConventionsReviewer`](javaConventionsReviewer) | A repository code-review agent — sandboxed on a repo root, it lists Java sources (`list_files_ending`), delegates each file to a `java_reviewer` sub-agent (`read_file`, `search_files`) primed with the [java-conventions](https://airails.dev) skill, and writes a markdown report (`write_file`) to `CONVENTIONS_REVIEW.md`. |
| [`macOSfm`](macOSfm) | The on-device Apple Foundation Model as provider (`-Dllm.provider=fm`) — checks availability, then summarizes a local file without the text leaving the machine. Omits `lightmetal.jar`, which would override the provider. |
| [`dreaming`](dreaming) | Dreaming (`Dreams`) — one model turn reorganizes an agent's memories and unread transcripts into a candidate store: reworded copies merged, outdated memories left out, facts from transcripts added, a gap report for a repeated mistake. Prints the dream report, then adopts or discards on your answer. Seeds its own memories and transcripts on the first run. |
| [`dreamingAgent`](dreamingAgent) | Memory and dreaming together: without arguments a chat session with an agent that stores memories (`withEpisodicMemory`) and records transcripts (`-Dtranscripts.enabled=true`); with `dream` one model turn reorganizes what those sessions left behind (`Dreams`) and adopts or discards on your answer. Needs a few sessions before a dream finds something to change. |
| [`assistant`](assistant) + [`zschat`](zschat) | A client/server pair: `assistant` is a fully loaded agent — every built-in tool (`withAllTools`), episodic memory, and the full skill catalog (`withSkills`) — served over HTTP together with the browser console (`withConsole`); `zschat` (zsmith chat) is the TUI chat client (`Chat`) that connects to it. See below. |

## Running `assistant` + `zschat`

`assistant` and `zschat` form a server/client pair. Start the agent server first, then connect the TUI client to the same port:

```sh
./assistant 8080   # serves the fully loaded agent over HTTP on :8080
./zschat   8080    # TUI chat client connecting to the same port
```

Both default to port `8080` when no argument is given.

`assistant` also serves the browser console on the same port: open `http://localhost:8080/` instead of, or next to, `zschat`.

## Common building blocks

- `new Agent(name, systemPrompt)` — create an agent.
- `.withTool(...)` / `.withTools(...)` — grant built-in [`Tools`](../zsmith) or custom `Tool` instances.
- `.withSubAgent(...)` — expose another agent as a delegated tool.
- `.withEpisodicMemory()` — add persistent `store_memory` / `recall_memory`.
- `.withSkills()` — load the discovered skill catalog and the `load_skill` tool.
- `.withMaxIterations(n)` — bound multi-step tool chains.
- `.withHttpServer(port)` — serve the agent over HTTP instead of the console.
- `.act()` — run the agent and return its final response.
