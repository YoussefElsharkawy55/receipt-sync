import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/** Local demo. IDs represent synthetic source-system receipts. */
public class ReceiptSync {
    private final ConcurrentHashMap<String, Long> receipts = new ConcurrentHashMap<>();

    int record(String id, String amount) {
        if (!id.matches("[A-Za-z0-9_-]{1,64}") || !amount.matches("[1-9][0-9]{0,11}"))
            return 400;
        long cents = Long.parseLong(amount);
        Long previous = receipts.putIfAbsent(id, cents);
        if (previous == null) return 201;
        return previous == cents ? 200 : 409;
    }

    HttpServer start(int port) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String[] path = exchange.getRequestURI().getRawPath().split("/", -1);
                int status;
                if (path.length != 3 || !path[1].equals("receipts")) status = 404;
                else if (!exchange.getRequestMethod().equals("PUT")) {
                    exchange.getResponseHeaders().set("Allow", "PUT");
                    status = 405;
                } else {
                    byte[] bytes = exchange.getRequestBody().readNBytes(13);
                    status = record(path[2], new String(bytes, StandardCharsets.US_ASCII));
                }
                String result = switch (status) {
                    case 201 -> "created";
                    case 200 -> "replayed";
                    case 409 -> "amount_conflict";
                    case 405 -> "use_put";
                    case 404 -> "unknown_route";
                    default -> "invalid_receipt";
                };
                byte[] response = ("{\"result\":\"" + result + "\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        return server;
    }

    public static void main(String[] args) throws Exception {
        new ReceiptSync().start(8080);
        System.out.println("Listening at http://127.0.0.1:8080");
    }
}
