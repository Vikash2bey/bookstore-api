# Bookstore API

A Java 21 and Spring Boot API for browsing books, managing a cart, and placing
orders. Checkout reserves stock, and the development profile includes a
simulated card payment gateway.

## Get started

You'll need Java 21 and Maven 3.6.3 or later. From the project directory, run:

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API starts at `http://localhost:8181`. The dev profile creates an in-memory
H2 database and adds sample books; both are reset when the application stops.
The [H2 console](http://localhost:8181/h2-console) uses the JDBC URL
`jdbc:h2:mem:bookstoredb`, username `sa`, and an empty password.

To build or run the tests:

```powershell
mvn package
mvn test
```

### JWT key for local development

If `JWT_SECRET_KEY` is not set, the dev profile generates a temporary signing
key at startup. Tokens signed with that key stop working after a restart. If
the variable is set, its value takes precedence and must be a Base64-encoded
key of at least 32 bytes.

If startup reports an invalid JWT key, you can remove the variable from your
current PowerShell session and let the dev profile generate one:

```powershell
Remove-Item Env:JWT_SECRET_KEY -ErrorAction SilentlyContinue
```

Alternatively, generate a key to use for this session:

```powershell
$key = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($key) } finally { $rng.Dispose() }
$env:JWT_SECRET_KEY = [Convert]::ToBase64String($key)
```

Keep the same key if you need tokens to remain valid across restarts. Store
production keys in a secret manager, not in source control.

## Try the API

With the dev server running, browse the endpoints in
[Swagger UI](http://localhost:8181/swagger-ui/index.html) or open the
[OpenAPI document](http://localhost:8181/v3/api-docs). Register or log in, then
use the returned token to authorize requests in Swagger UI.

For example, in PowerShell:

```powershell
$body = @{
    username = "Alice"
    email = "alice@example.com"
    password = "password123"
} | ConvertTo-Json
$auth = Invoke-RestMethod -Method Post -Uri http://localhost:8181/api/auth/register `
    -ContentType "application/json" -Body $body

$headers = @{ Authorization = "Bearer $($auth.token)" }
Invoke-RestMethod -Uri http://localhost:8181/api/books
Invoke-RestMethod -Uri http://localhost:8181/api/cart -Headers $headers
```

Registration returns HTTP 201. For an existing account, use
`POST /api/auth/login` with `email` and `password` instead. Both responses
include `token`, `tokenType`, `userId`, `email`, and `name`.

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/register` | Register and receive a token |
| POST | `/api/auth/login` | Log in and receive a token |
| GET | `/api/books` | List active books |
| GET | `/api/cart` | Get or create your cart |
| POST | `/api/cart/items` | Add a book to your cart |
| PUT | `/api/cart/items/{bookId}` | Update an item's quantity |
| DELETE | `/api/cart/items/{bookId}` | Remove an item |
| POST | `/api/orders` or `/api/orders/checkout` | Create an order from your cart |
| GET | `/api/orders` | List your orders |
| GET | `/api/orders/{orderId}` | Get one of your orders |
| POST | `/api/orders/{orderId}/pay` | Pay for an order |

Cart, order, and payment endpoints require `Authorization: Bearer <token>`.
To add an item, send `{"bookId":1,"quantity":2}`; `bookId` must be positive
and `quantity` must be at least one. To update an item, send
`{"quantity":2}`. The payment endpoint accepts an optional `paymentMethod`
query parameter; `CARD` is the default and currently the only supported value.

Order creation accepts an optional `Idempotency-Key` header of up to 255
characters. A sequential retry with the same user and key returns the saved
order. Concurrent submissions with the same key are **not** guaranteed to be
deduplicated.

Application errors include `timestamp`, `status`, `code`, and `message`.
Validation errors also include an `errors` array with field names and messages;
the field may be `null` for errors that do not belong to a specific field.
Unexpected controller errors and invalid bearer tokens return generic messages
without exposing internal exception details. Spring Security handles other
authentication and authorization failures.

## Orders and payments

Checkout locks the relevant stock rows, deducts inventory, clears the cart, and
creates a `PENDING_PAYMENT` order. Prices are captured at checkout, so later
catalog changes do not affect the order total. The response includes
`expiresAt`, expressed in the server's local time.

By default, stock is reserved for 15 minutes. A scheduled job checks every
minute for overdue orders, marks them `EXPIRED`, and restores stock. Payment
also checks the deadline. Once payment starts, expiry does not release the
stock, even if the payment finishes after the deadline. Concurrent payment
attempts receive a conflict response.

Rejected payments and unsupported payment methods mark the order `FAILED` and
restore its stock. Failed or expired orders cannot be paid; paying an already
paid order again does not charge it again. The payment service rejects callers
that already hold a transaction so the provider call does not retain database
locks.

An exception or crash during payment can leave an order in
`PAYMENT_IN_PROGRESS`. Its outcome may be unknown, so the application does not
automatically retry or expire it. An operator must confirm that the original
attempt has stopped, check the provider's outcome, and reconcile the order and
stock manually. `payment_started_at` records when the attempt began; there is
currently no administrative reconciliation interface.

Existing `CREATED` orders are not migrated automatically. For older orders
without an expiry timestamp, the deadline is their creation time plus the
configured reservation duration. Application instances should use synchronized
clocks and the same local time zone.

## Configuration and deployment

The main settings are in `src/main/resources/application.yml`; local overrides
are in `src/main/resources/application-dev.yml`.

| Environment variable | Default | Description |
|---|---|---|
| `SERVER_PORT` | `8080`, or `8181` in `dev` | HTTP port |
| `JWT_SECRET_KEY` | Generated in `dev`; otherwise required | Base64-encoded random key of at least 32 bytes |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | Required outside `dev` | Database connection settings |
| `CORS_ALLOWED_ORIGINS` | None, or `http://localhost:3000` in `dev` | Comma-separated browser origins |
| `ORDER_RESERVATION_DURATION` | `PT15M` | Positive ISO-8601 duration, such as `PT30M` |
| `ORDER_EXPIRATION_CHECK_INTERVAL` | `PT1M` | ISO-8601 cleanup interval, such as `PT30S` |

Do not activate `dev` in production: it enables the H2 console, sample data,
schema updates, and simulated payments. The default profile disables those
features and requires an external database and JWT key. Before deployment,
provide a pre-migrated schema, an appropriate database driver, and a real
`CardPaymentGateway` implementation. The project does not currently include a
production database driver or payment provider.

Use the same JWT key across application instances. Rotating it invalidates
existing tokens, as does the change from the previous SHA-256-derived secret.
The application checks key length and encoding, but cannot verify that a key is
random; generate it with a cryptographically secure random generator.

## Tests

The unit tests mock repositories and payment collaborators. Integration tests
use H2 and MockMvc to cover API validation, transactions, reservations,
payments, and concurrency scenarios.
