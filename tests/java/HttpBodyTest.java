import api.Http;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

public final class HttpBodyTest {

    private static int failures;

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(
            new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/echo", exchange -> {
            // HttpExchange attributes are shared by the context, so each request must be parsed anew.
            String email = Http.body(exchange).get("email").getAsString();
            byte[] response = email.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();

        try {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/echo");
            check("first@example.test".equals(post(endpoint, "first@example.test")),
                "first request body is parsed");
            check("second@example.test".equals(post(endpoint, "second@example.test")),
                "a later request on the same context has its own body");
        } finally {
            server.stop(0);
        }

        System.out.println(failures == 0
            ? "HttpBodyTest: all checks passed"
            : "HttpBodyTest: " + failures + " check(s) failed");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static String post(URI endpoint, String email) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) endpoint.toURL().openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            byte[] request = ("{\"email\":\"" + email + "\"}").getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(request.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(request);
            }
            if (connection.getResponseCode() != 200) {
                throw new IOException("Unexpected HTTP status: " + connection.getResponseCode());
            }
            try (InputStream input = connection.getInputStream()) {
                return new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void check(boolean condition, String label) {
        if (!condition) {
            failures++;
            System.out.println("FAILED: " + label);
        }
    }
}
