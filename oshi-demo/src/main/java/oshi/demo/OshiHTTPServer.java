/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.demo;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import oshi.SystemInfo;
import oshi.annotation.SuppressForbidden;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;

/**
 * Demo class to vend OSHI JSON data via an HTTP Webserver, using the JDK's built-in {@link HttpServer}.
 * <p>
 * This is for demonstration only not to be used in production code.
 * <p>
 * Every path answers a {@code GET} with the whole {@link SystemInfo} object as JSON. {@code HEAD} returns the headers
 * only, and any other method gets {@code 405 Method Not Allowed}.
 */
@SuppressForbidden(reason = "com.sun.net.httpserver is a supported API, exported by the jdk.httpserver module")
public final class OshiHTTPServer {
    // port to listen for connections
    private static final int PORT = 8080;

    private static final Logger logger = LoggerFactory.getLogger(OshiHTTPServer.class);

    private static final String JSON = "application/json; charset=UTF-8";

    // ObjectWriter is immutable and safe to share between request threads
    private static final ObjectWriter WRITER = new ObjectMapper().writerWithDefaultPrettyPrinter();

    private OshiHTTPServer() {
    }

    /**
     * Entry point. Serves until the process is stopped.
     *
     * @param args command line arguments
     * @throws IOException if the server cannot bind to its port
     */
    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/", OshiHTTPServer::handle);
        // a dedicated thread per concurrent request, as building the JSON can take a few seconds
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        logger.info("Server started. Listening for connections on port {}", PORT);
    }

    private static void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            Headers headers = exchange.getResponseHeaders();
            headers.set("Server", "OSHI HTTP Server");

            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                logger.debug("405 Method Not Allowed: {}", method);
                headers.set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
                return;
            }

            if ("HEAD".equals(method)) {
                headers.set("Content-Type", JSON);
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            // Possibly could use the request path to work down OSHI's JSON tree and only return the relevant info
            // instead of the entire SystemInfo object.
            byte[] content;
            try {
                content = WRITER.writeValueAsBytes(new SystemInfo());
            } catch (JacksonException e) {
                logger.error("Unable to serialize SystemInfo", e);
                exchange.sendResponseHeaders(500, -1);
                return;
            }
            headers.set("Content-Type", JSON);
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(content);
            }
            logger.debug("Data {} returned", exchange.getRequestURI());
        }
    }
}
