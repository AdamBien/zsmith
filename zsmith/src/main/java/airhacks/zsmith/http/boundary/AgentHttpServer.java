package airhacks.zsmith.http.boundary;

import static airhacks.zsmith.http.Requirement.Rn.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import airhacks.zsmith.http.Requirement;
import airhacks.zsmith.http.control.ActHandler;
import airhacks.zsmith.http.control.ChatHandler;
import airhacks.zsmith.http.control.ConsoleFiles;
import airhacks.zsmith.http.control.Sessions;
import airhacks.zsmith.logging.control.Log;

/// The conversations of one agent over HTTP: `POST /chat` and `POST /act`, each within
/// the session the `X-Session-Id` header names, and — where switched on — the console
/// at the root address.
public class AgentHttpServer {

    static String HOST = "0.0.0.0";
    static int BACKLOG = 0;

    final HttpServer server;
    final ExecutorService executor;
    final ChatHandler chat;
    final ActHandler act;
    final ConsoleFiles console;

    AgentHttpServer(HttpServer server, ExecutorService executor, ChatEngine engine, ConsoleFiles console) {
        var sessions = new Sessions();
        this.server = server;
        this.executor = executor;
        this.chat = new ChatHandler(engine, sessions);
        this.act = new ActHandler(engine, sessions);
        this.console = console;
    }

    /// `start-server` — without the console: the root address answers not found.
    @Requirement({ R1_1, R1_3, R5_3 })
    public static AgentHttpServer start(ChatEngine engine, int port) {
        return start(engine, port, null);
    }

    /// `start-server` — with the console that ships in the jar at the root address.
    @Requirement({ R1_1, R1_3, R5_1 })
    public static AgentHttpServer startWithConsole(ChatEngine engine, int port) {
        return start(engine, port, ConsoleFiles.bundled());
    }

    /// `start-server` — with the given console files at the root address, or without a
    /// console when there are none.
    @Requirement({ R1_1, R1_3 })
    public static AgentHttpServer start(ChatEngine engine, int port, ConsoleFiles console) {
        try {
            var http = HttpServer.create(new InetSocketAddress(HOST, port), BACKLOG);
            var executor = Executors.newCachedThreadPool();
            var server = new AgentHttpServer(http, executor, engine, console);
            http.createContext("/chat", server::chat);
            http.createContext("/act", server::act);
            if (console != null) {
                http.createContext("/", server::deliverConsole);
            }
            http.setExecutor(executor);
            http.start();
            Log.agent("HTTP server listening on " + HOST + ":" + http.getAddress().getPort()
                    + (console == null ? "" : " — console at the root address"));
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to start HTTP server on port " + port, e);
        }
    }

    /// `report-port`
    @Requirement(R1_2)
    public int port() {
        return this.server.getAddress().getPort();
    }

    /// `stop-server`
    @Requirement(R1_4)
    public void stop() {
        this.server.stop(0);
        this.executor.shutdownNow();
    }

    /// `chat` — answer a submitted message within a session.
    @Requirement({ R2_1, R2_2, R2_3, R2_4, R2_5, R4_1, R4_2, R4_3, R4_4, R4_5 })
    public void chat(HttpExchange exchange) throws IOException {
        this.chat.handle(exchange);
    }

    /// `act` — let the agent act within a session, from a seed or from the go trigger.
    @Requirement({ R3_1, R3_2, R3_3, R3_4, R4_1, R4_2, R4_3, R4_4, R4_5 })
    public void act(HttpExchange exchange) throws IOException {
        this.act.handle(exchange);
    }

    /// `deliver-console` — hand the files of the console to a browser.
    @Requirement({ R5_1, R5_2, R5_4, R5_5, R5_6, R5_7 })
    public void deliverConsole(HttpExchange exchange) throws IOException {
        this.console.handle(exchange);
    }
}
