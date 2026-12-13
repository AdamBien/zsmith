# Console
> Let a person converse with a served agent from a browser, in a terminal-like transcript with one prompt.

## Boundary
<!-- conversing -->
- `submit-input` — take one line from the prompt as a message or a command
- `send-message` — send a message to the agent and show its answer
- `trigger-act` — let the agent act without a message, or from a seed

<!-- session -->
- `show-session` — show the session id of the conversation
- `start-session` — begin a fresh conversation

<!-- prompt -->
- `show-help` — list the commands
- `recall-input` — bring an earlier input back into the prompt

## Requirements

### R1: Submit an input
- R1.1 — When a person presses Enter in the prompt, the BC shall submit the prompt's text as one input.
- R1.2 — When an input is submitted, the BC shall add it to the transcript as an entry of the person.
- R1.3 — When an input is submitted, the BC shall empty the prompt.
- R1.4 — If the input is blank, then the BC shall send nothing and add no entry.
- R1.5 — When an entry is added, the BC shall scroll the transcript to that entry.
- R1.6 — The BC shall keep the focus on the prompt.
- R1.7 — If an input starts with `/` and names no command, then the BC shall add an error entry that names the input and `/help`, and send nothing.

### R2: Send a message
- R2.1 — When a person submits an input that does not start with `/`, the BC shall send it to the agent as a chat message.
- R2.2 — When the agent answers, the BC shall add the answer to the transcript as an entry of the agent.
- R2.3 — While a call to the agent is open, the BC shall show a busy indication.
- R2.4 — If a person submits an input while a call is open, then the BC shall send nothing and keep the text in the prompt.
- R2.5 — When a call ends, the BC shall remove the busy indication.
- R2.6 — If the agent answers a call with a failure, then the BC shall add an error entry with the status and the text of the failure.
- R2.7 — If the agent cannot be reached, then the BC shall add an error entry that states the agent is unreachable.

### R3: Trigger an act
- R3.1 — When a person submits `/act`, the BC shall ask the agent to act without a seed.
- R3.2 — When a person submits `/act` followed by a text, the BC shall ask the agent to act with that text as the seed.
- R3.3 — When the agent answers an act, the BC shall add the answer to the transcript as an entry of the agent.

### R4: Keep one session
- R4.1 — While no session id is known, the BC shall call the agent without a session id.
- R4.2 — When the agent answers with a session id, the BC shall send that session id with every later call.
- R4.3 — When a person submits `/session`, the BC shall add an entry that shows the session id.
- R4.4 — If a person submits `/session` while no session id is known, then the BC shall add an entry that states no session is established.
- R4.5 — When a person submits `/new`, the BC shall forget the session id.
- R4.6 — When a person submits `/new`, the BC shall empty the transcript.

### R5: Show help
- R5.1 — When a person submits `/help`, the BC shall add an entry that lists `/act`, `/session`, `/new` and `/help`, each with its meaning.

### R6: Recall an input
- R6.1 — When a person presses Arrow Up in the prompt, the BC shall put the input submitted before the shown one into the prompt.
- R6.2 — When a person presses Arrow Down in the prompt, the BC shall put the input submitted after the shown one into the prompt.
- R6.3 — If a person presses Arrow Down at the newest input, then the BC shall empty the prompt.
- R6.4 — If a person presses Arrow Up and no earlier input exists, then the BC shall leave the prompt unchanged.

### R7: Keep the conversation of a browser tab
- R7.1 — When a person loads the page again in the same browser tab, the BC shall show the transcript as it was.
- R7.2 — When a person loads the page again in the same browser tab, the BC shall continue with the same session id.
- R7.3 — When a person loads the page again in the same browser tab, the BC shall keep the inputs to recall.
- R7.4 — When a person opens the console in a new browser tab, the BC shall start with an empty transcript and no session id.
- R7.5 — If a person loads the page again while a call is open, then the BC shall show no busy indication and accept the next input. _(why: the answer of that call is lost with the page)_

### R8: Render an answer
- R8.1 — The BC shall render headings, paragraphs, bold, italic, inline code, fenced code blocks, ordered lists, unordered lists, links and block quotes of an agent's entry.
- R8.2 — When a person follows a link of an answer, the BC shall open it in a new browser tab.
- R8.3 — The BC shall show markup in an answer as text and never run it. _(why: an answer can carry text from any page or file the agent read)_
- R8.4 — If the address of a link is not a web address, then the BC shall show the link as text.
- R8.5 — The BC shall show an entry of the person and an error entry as written.

## Entities
- Transcript, Entry, Session, InputHistory

## Decisions
<!-- append-only confirmed choices with rejected alternatives; rationale, not contract — no test; supersede, never edit -->
- D1 — The console is terminal-like: one transcript, one prompt line, slash commands, input recall. _(why: it mirrors the terminal client, keyboard first; rejected: a chat application with bubbles and buttons, and both inputs side by side)_
- D2 — The console keeps the session id, the transcript and the inputs for the life of a browser tab. _(why: the agent offers no way to read a conversation back, and two tabs in one session would interleave; rejected: the session id alone, and a browser-wide conversation that survives a restart)_
- D3 — An answer renders the core set of Markdown. _(why: it covers what agents write without a library; rejected: tables in addition, and code blocks and links alone)_

## Out of scope
<!-- weighed and deliberately excluded -->
- Delivery of the console's files to the browser, and the switch that offers the console — `http`
- A time limit on a call, and a way to cancel one
- Progress of the agent's tool calls, and an answer that arrives piece by piece
- Tables and images in an answer
- An input that spans several lines
- Sign-in, and the choice between several agents or addresses
- The conversation as the agent holds it — the console shows what this tab saw
- Colors and layout — the web conventions of the stack
