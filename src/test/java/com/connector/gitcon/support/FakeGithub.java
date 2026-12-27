package com.connector.gitcon.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

public class FakeGithub {

    private record Reply(int status, String body, boolean hasNextPage) {
    }

    private final HttpServer server;
    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final Map<String, Queue<Reply>> firstReplies = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> requestBodies = new CopyOnWriteArrayList<>();

    public FakeGithub() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reply(String path, int status, String body) {
        replies.put(path, new Reply(status, body, false));
    }

    public void replyOnce(String path, int status, String body) {
        firstReplies.computeIfAbsent(path, key -> new ConcurrentLinkedQueue<>())
                .add(new Reply(status, body, false));
    }

    public void replyPage(String path, int page, String body, boolean hasNextPage) {
        replies.put(pagePath(path, page), new Reply(200, body, hasNextPage));
    }

    public void replyPageError(String path, int page, int status, String body) {
        reply(pagePath(path, page), status, body);
    }

    public List<String> requests() {
        return requests;
    }

    public List<String> requestBodies() {
        return requestBodies;
    }

    public void reset() {
        replies.clear();
        firstReplies.clear();
        requests.clear();
        requestBodies.clear();
    }

    public void stop() {
        server.stop(0);
    }

    private String pagePath(String path, int page) {
        return path + "?per_page=100&page=" + page;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        requests.add(path);
        requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

        Queue<Reply> queued = firstReplies.get(path);
        Reply reply = queued == null ? null : queued.poll();
        if (reply == null) {
            reply = replies.getOrDefault(path, new Reply(404, "{\"message\":\"Not Found\"}", false));
        }
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (reply.hasNextPage()) {
            exchange.getResponseHeaders().add("Link", "<https://example.com?page=2>; rel=\"next\"");
        }
        exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}