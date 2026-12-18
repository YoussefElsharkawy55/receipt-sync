# Receipt Sync

A source system sends a receipt, loses the HTTP response and retries. This Java 21+ demo makes the retry safe by storing the first amount for each source ID. It runs on loopback and uses synthetic data.

## Run with JDK 21 or later

Clone this repository and run the following commands from its root. Only the JDK is required. The tests start their own HTTP server on an ephemeral port.

```powershell
javac -d out ReceiptSync.java ReceiptSyncTest.java
java -cp out ReceiptSyncTest
java -cp out ReceiptSync
```

In another terminal, run the first command twice and then change the amount.

```powershell
curl.exe -i -X PUT http://127.0.0.1:8080/receipts/A1 --data-binary "1250"
curl.exe -i -X PUT http://127.0.0.1:8080/receipts/A1 --data-binary "1251"
```

| Request | Response | Stored cents |
|---|---|---|
| First A1 with 1250 | 201 created | 1250 |
| Retry A1 with 1250 | 200 replayed | 1250 |
| A1 with 1251 | 409 amount_conflict | 1250 |
| Zero, negative or over 12 digits | 400 invalid_receipt | unchanged |

IDs accept 1–64 ASCII letters, digits, underscores or hyphens. Send positive integer cents without leading zeros. A single atomic putIfAbsent prevents a race between checking the ID and inserting it. The test exercises HTTP responses and submits the same ID 100 times concurrently to the storage method.

## What happens when two amounts arrive together?

[The test](ReceiptSyncTest.java) sends 20 asynchronous HTTP requests for one new ID. Half send 427 cents and half send 428. Either amount can win. Exactly one request must create the receipt, nine must replay it and ten must report a conflict. The test checks the status and JSON body for every request.

In [the service](ReceiptSync.java), the atomic insert decides the winner. A separate lookup followed by a write would leave a window for two callers to see an empty slot.

## Design limits

The in-memory map loses state on restart, grows without a limit and covers one process. No authentication or real financial processing is included. For multiple instances, use a database unique key on (source, receipt_id), insert in a transaction, and compare the stored amount on conflict. Add an outbox in that transaction if another service must receive events. Test a crash after commit but before the client receives a response.
