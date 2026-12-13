/// # Http
/// > Serve an agent's conversations to network clients, one conversation per session, and deliver the console to a browser.
///
/// ## Boundary
/// <!-- lifetime -->
/// - `start-server` — listen on a port and serve the conversations of one agent
/// - `report-port` — answer the port the server listens on
/// - `stop-server` — end the server
///
/// <!-- conversing -->
/// - `chat` — answer a submitted message within a session
/// - `act` — let the agent act within a session, from a seed or from the go trigger
///
/// <!-- console -->
/// - `deliver-console` — hand the files of the console to a browser
///
/// ## Requirements
///
/// ### R1: Run the server
/// - R1.1 — When the server is started with a port, the BC shall listen on that port on every network interface.
/// - R1.2 — The BC shall answer the port it listens on.
/// - R1.3 — If the port cannot be opened, then the BC shall fail the start and name the port.
/// - R1.4 — When the server is stopped, the BC shall accept no further call.
///
/// ### R2: Chat
/// - R2.1 — When a client submits a message, the BC shall answer the text the conversation answers.
/// - R2.2 — If the message is empty, then the BC shall refuse the call.
/// - R2.3 — If a chat call submits no text, then the BC shall refuse the call and name the accepted kind of call.
/// - R2.4 — If the conversation fails, then the BC shall answer a failure with the message of that failure.
/// - R2.5 — If the conversation answers nothing, then the BC shall answer an empty text.
///
/// ### R3: Act
/// - R3.1 — When a client calls act with a seed, the BC shall run the conversation from that seed.
/// - R3.2 — If a client calls act without a seed, then the BC shall run the conversation from the seed `go`.
/// - R3.3 — If an act call submits no text, then the BC shall refuse the call and name the accepted kind of call.
/// - R3.4 — If the conversation fails, then the BC shall answer a failure with the message of that failure.
///
/// ### R4: Keep sessions apart
/// - R4.1 — When a call carries a session id, the BC shall run the call in the conversation of that session.
/// - R4.2 — If a call carries no session id or a blank one, then the BC shall create a fresh session id for it.
/// - R4.3 — The BC shall answer every chat call and every act call with the session id it ran in.
/// - R4.4 — While a call of a session runs, the BC shall hold the next call of that session until the first ends. _(why: one conversation has one memory, and two turns at once would interleave in it)_
/// - R4.5 — The BC shall run calls of different sessions at the same time.
///
/// ### R5: Deliver the console
/// - R5.1 — Where the console is switched on, when a browser asks for the root address, the BC shall deliver the page of the console.
/// - R5.2 — Where the console is switched on, the BC shall deliver each file of the console with the content type of its kind.
/// - R5.3 — If the console is not switched on, then the BC shall answer the root address and every console file as not found.
/// - R5.4 — If a request names a file outside the console, then the BC shall answer not found.
/// - R5.5 — If a request names the spec file of the console, then the BC shall answer not found.
/// - R5.6 — If a request names a console file that does not exist, then the BC shall answer not found.
/// - R5.7 — If a request for a console file is not a read, then the BC shall refuse it and name the accepted kind of call.
///
/// ## Decisions
/// <!-- append-only confirmed choices with rejected alternatives; rationale, not contract — no test; supersede, never edit -->
/// - D1 — The script that serves the agent switches the console on. _(why: the server listens on every network interface and the agent may run tools unattended, so a page that drives it is never offered by accident; rejected: the console with every served agent, and a configuration property)_
///
/// ## Out of scope
/// <!-- weighed and deliberately excluded -->
/// - Giving each session its own agent and conversation memory — `agent` R5.1
/// - What the console shows and does — `console`
/// - Sign-in, encrypted transport and calls from pages of another origin
/// - Limiting the server to this machine
/// - Ending a session and forgetting its id
/// - An answer that arrives piece by piece
/// - The AgentCore runtime contract — `agentcore`
package airhacks.zsmith.http;
