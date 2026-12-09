# Bookstore API

A REST API for a small bookstore, built with Java 21 and Spring Boot. Customers
can browse books, manage a cart, and place orders. Checkout reserves stock
until payment is completed or the reservation expires.

## Get started

Install Java 21 and Maven 3.6.3 or later, then start the application from the
project directory:

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API is available at `http://localhost:8181`. The dev profile uses an
in-memory H2 database and loads a few sample books. Data is lost when the
application stops.

To inspect the database, open the
[H2 console](http://localhost:8181/h2-console) and use the JDBC URL
`jdbc:h2:mem:bookstoredb`, username `sa`, and an empty password.

To build or run the tests:

```powershell
mvn package
mvn test
```

### JWT key for local development

The dev profile generates a signing key at startup when `JWT_SECRET_KEY` is
not set. Any tokens issued with that key stop working after a restart. If you
set the variable, its value must be Base64-encoded and decode to at least 32
bytes.

If startup reports an invalid JWT key, you can remove the variable from your
current PowerShell session and let the dev profile generate one:

```powershell
Remove-Item Env:JWT_SECRET_KEY -ErrorAction SilentlyContinue
```

Alternatively, generate a key and start the application from the same
PowerShell session:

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

Registration returns HTTP 201. If you already have an account, use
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

At checkout, the API locks the relevant stock rows, deducts inventory, clears
the cart, and creates a `PENDING_PAYMENT` order. It saves the current item
prices, so later catalog changes do not affect the total. The response includes
`expiresAt` in the server's local time.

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

If an exception or crash interrupts a payment, the order may remain in
`PAYMENT_IN_PROGRESS`. Because the provider's result may be unknown, the
application will not retry or expire it automatically. An operator must first
confirm that the original attempt has stopped, then check the provider's result
and reconcile the order and stock manually. The `payment_started_at` field
records when the attempt began. There is no administrative reconciliation
interface yet.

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

The dev profile is intended for local use only. It enables the H2 console,
sample data, schema updates, and simulated payments, so do not activate it in
production. The default profile disables those features and requires an
external database and JWT key.

Before deploying, prepare the database schema and add a suitable database
driver and a real `CardPaymentGateway` implementation. Neither a production
database driver nor a real payment provider is included in this project.

Use the same JWT key across application instances. Rotating it invalidates
existing tokens, as does the change from the previous SHA-256-derived secret.
The application checks key length and encoding, but cannot verify that a key is
random; generate it with a cryptographically secure random generator.

## Tests

The unit tests mock repositories and payment collaborators. Integration tests
use H2 and MockMvc to cover API validation, transactions, reservations,
payments, and concurrency scenarios.
