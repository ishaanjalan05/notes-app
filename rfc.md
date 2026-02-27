### RFC: Architecture and Concurrency Tradeoffs

#### 1. System Diagram

![system diagram](./system.jpeg)

#### 2. gRPC vs. GraphQL vs. REST Tradeoffs

**Why gRPC is Preferred for Internal Service-to-Service Calls**
In this architecture, gRPC is used for communication between the `NoteSummaryWorker` and the `MockNoteSummaryService`, alongside Protobufs for the Redis queue payload. A company would prefer this setup for internal backend communication for two primary reasons:

* **Strict Contracts and Type Safety:** Protobuf enforces a strict schema. By defining `NoteSummaryEvent` explicitly, both the worker and the queue agree exactly on the shape of the data (id, status, text, timestamp). This completely eliminates the fragility of the previous string-parsing prototype (e.g., splitting on `::`), preventing boundary and runtime serialization failures.
* **Performance and Efficiency:** gRPC sends data as binary instead of bulky JSON text. Since binary is way smaller and faster for computers to pack and unpack, it's a huge deal for performance. This speed is really important when a worker is trying to pull thousands of queued events from Redis and send them to other microservices as fast as possible.

**Where GraphQL is the Better Choice**
In this same system, GraphQL remains the superior choice for the **Client-to-Server boundary**

* **Solving Over-fetching and Under-fetching:** A highly interactive UI often requires different data shapes for different components. The sidebar might only need a note's `id` and `title`, while the main editor requires the full `content` and `summary`. GraphQL allows the frontend to request precisely the fields it needs in a single request so we aren't downloading extra junk (over-fetching) or having to make multiple requests to get everything (under-fetching). gRPC is way too strict for this kind of frontend flexibility, and getting it to work directly in the browser is still kind of a headache.

**The Role of REST**
REST is ideal for public-facing APIs or when strict resource caching is required. It relies on standard HTTP methods and stateless operations. However, in this system, using REST would get very messy very fast. For example, to handle the UI's varied data needs, we might have to create `/api/notes`, `/api/notes/{id}/summary`, and `/api/notes/sidebar`. GraphQL condenses this into a single, flexible `/graphql` endpoint, making it vastly superior for our Next.js UI integration.

--- 

#### 3. The Race Condition: Stale Data Prevention

When a user edits a note rapidly, asynchronous event-driven architecture introduces the risk of out-of-order processing. Here is the step-by-step trace of how the timestamp guard prevents stale data from overwriting fresh data in the UI:

**The Setup:**

1. The user types "Edit A" (Event A). The UI sends the mutation, and the backend pushes `NoteSummaryEvent A` to Redis with `Timestamp = 100`.
2. Immediately after, the user types "Edit B" (Event B). The backend pushes `NoteSummaryEvent B` to Redis with `Timestamp = 105`.

**The Race:**

3. The `NoteSummaryWorker` pops Event A and calls the gRPC service.
4. The `NoteSummaryWorker` (or a second concurrent worker) pops Event B and calls the gRPC service.
5. Due to network latency or differing processing times, the gRPC service finishes processing Event B *faster* than Event A.

**How the Timestamp Guard handles this:**

6. **Event B Finishes First:** The worker updates the `EventLog` to `COMPLETED` and pushes a WebSocket message: `{summary: "Summary of Edit B", status: "COMPLETED", timestamp: 105}`.
7. **UI Handles Event B:** The Next.js frontend receives the message. It compares the incoming timestamp (`105`) against the currently displayed summary's timestamp (which is null or older). Since `105 > current`, the UI updates the DOM, hiding the loading skeleton and displaying "Summary of Edit B".
8. **Event A Finishes Second:** The worker finally gets the delayed response for Event A. It updates the database and pushes the WebSocket message: `{ summary: "Summary of Edit A", status: "COMPLETED", timestamp: 100 }`.
9. **UI Handles Event A:** The frontend receives the message. It compares the incoming timestamp (`100`) against the currently displayed summary's timestamp (`105`). Because `100 < 105`, the frontend recognizes this as stale data. It silently discards the message.

By pushing the timestamp validation to the frontend edge, the system guarantees that eventual consistency does not result in a visually regressive user experience.


#### 4. Sequence Diagram

![sequence diagram](./sequence.jpeg)