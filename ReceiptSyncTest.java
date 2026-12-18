import java.net.URI;
import java.net.http.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;

public class ReceiptSyncTest {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        var service = new ReceiptSync();
        var server = service.start(0);
        try (var client = HttpClient.newHttpClient()) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/receipts/A1");
            for (String sample : new String[]{"1250:201","1250:200","1251:409","1250:200","0:400","-1:400","1234567890123:400"}) {
                var pair = sample.split(":");
                var request = HttpRequest.newBuilder(uri).PUT(HttpRequest.BodyPublishers.ofString(pair[0])).build();
                check(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode() == Integer.parseInt(pair[1]));
            }
            check(client.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 405);
            check(service.record("bad id","1") == 400);
            var calls = IntStream.range(0,100).mapToObj(i ->
                CompletableFuture.supplyAsync(() -> service.record("B2","300"))).toList();
            check(calls.stream().filter(f -> f.join() == 201).count() == 1);
            check(calls.stream().filter(f -> f.join() == 200).count() == 99);
            // Race two amounts for a fresh ID over real HTTP. Either amount may win.
            var race = uri.resolve("/receipts/race");
            var requests = IntStream.range(0, 20).mapToObj(i ->
                HttpRequest.newBuilder(race).timeout(java.time.Duration.ofSeconds(10))
                    .PUT(HttpRequest.BodyPublishers.ofString(i % 2 == 0 ? "427" : "428")).build()
            ).toList();
            var pending = requests.stream().map(request ->
                client.sendAsync(request, HttpResponse.BodyHandlers.ofString())).toList();
            var results = pending.stream().map(CompletableFuture::join).toList();
            var statuses = results.stream().map(HttpResponse::statusCode).toList();
            check(java.util.Collections.frequency(statuses, 201) == 1);
            int winner = statuses.indexOf(201);
            for (int i = 0; i < results.size(); i++) {
                boolean sameAmount = i % 2 == winner % 2;
                int expected = i == winner ? 201 : sameAmount ? 200 : 409;
                String label = i == winner ? "created" : sameAmount ? "replayed" : "amount_conflict";
                check(statuses.get(i) == expected);
                check(results.get(i).body().equals("{\"result\":\"" + label + "\"}"));
            }
            System.out.println("Passed validation, 100 same-amount calls and 20 competing HTTP requests");
        } finally {
            server.stop(0);
        }
    }
}
