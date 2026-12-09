# Bookstore API

A Java 21 / Spring Boot REST API for a book catalog, authenticated carts, orders,
stock reservations and simulated card payments. It uses Spring Data JPA, H2,
JWT authentication, MapStruct and Bean Validation.

## Run locally

Requirements: Java 21 and Maven 3.6.3 or later.

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

With the `dev` profile, the base URL is `http://localhost:8181`. The in-memory database is reset
when the application stops. The H2 console is at `http://localhost:8181/h2-console`
with JDBC URL `jdbc:h2:mem:bookstoredb`, username `sa`, and an empty password.
Sample books are added when the database is empty.

The default profile is not a local demo: it disables schema creation, SQL
initialization, H2 console access, sample data and the simulated payment gateway.
Provide `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, a pre-migrated
schema and a real `CardPaymentGateway` implementation. The project includes no
production database driver or payment gateway; add and configure them before
deployment. Set `CORS_ALLOWED_ORIGINS` to a comma-separated list when browser
access is required. Never activate `dev` in production.

### JWT signing key

The `dev` profile generates a temporary key if `JWT_SECRET_KEY` is unset; tokens
signed with it become invalid on restart. An explicitly set `JWT_SECRET_KEY`
takes precedence, even if it is invalid. If startup reports an invalid key,
unset the variable for local development:

```powershell
Remove-Item Env:JWT_SECRET_KEY -ErrorAction SilentlyContinue
```

To supply a persistent local key, generate one and set it before starting:

```powershell
$key = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($key) } finally { $rng.Dispose() }
$env:JWT_SECRET_KEY = [Convert]::ToBase64String($key)
```

Outside `dev`, `JWT_SECRET_KEY` is required and must be a Base64-encoded,
cryptographically random key of at least 32 bytes. Inject it from a secret
manager in production; never use the generated dev key there. All instances
must share the same key, and rotation invalidates existing tokens. The change
from the previous SHA-256-derived secret also invalidates existing tokens.

## API documentation

With the application running, open
[`/swagger-ui/index.html`](http://localhost:8181/swagger-ui/index.html) for the
interactive API documentation or [`/v3/api-docs`](http://localhost:8181/v3/api-docs)
for the OpenAPI JSON. In Swagger UI, use **Authorize** with the token returned by
registration or login. Cart, order and payment endpoints require a bearer token.

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/auth/register` | Register and return a token |
| POST | `/api/auth/login` | Authenticate and return a token |
| GET | `/api/books` | List active books |
| GET | `/api/cart` | Get or create the current user's cart |
| POST | `/api/cart/items` | Add a book and quantity |
| PUT | `/api/cart/items/{bookId}` | Set a cart item's quantity |
| DELETE | `/api/cart/items/{bookId}` | Remove a cart item |
| POST | `/api/orders` or `/api/orders/checkout` | Create an order from the cart |
| GET | `/api/orders` | List the current user's orders |
| GET | `/api/orders/{orderId}` | Get an order owned by the current user |
| POST | `/api/orders/{orderId}/pay` | Pay an order; optional `paymentMethod`, currently only `CARD` (default, case-insensitive) |

Register with JSON `{"username":"Alice","email":"alice@example.com","password":"password123"}`.
Login uses `{"email":"alice@example.com","password":"password123"}`. Both return
`token`, `tokenType`, `userId`, `email` and `name`. Add the token to protected
requests as `Authorization: Bearer <token>`. For example:

```powershell
curl.exe -X POST http://localhost:8181/api/cart/items `
  -H "Authorization: Bearer <token>" `
  -H "Content-Type: application/json" `
  -d '{\"bookId\":1,\"quantity\":2}'
```

The add-item body requires a positive `bookId` and a quantity of at least one.
The update-item body is `{"quantity":2}`. Order creation optionally accepts an
`Idempotency-Key` header, up to 255 characters. A previously saved order for the
same user and key is returned on a sequential retry; concurrent submissions of
the same key are **not** guaranteed to be deduplicated.

Application and request-validation errors use JSON with `timestamp`, `status`,
`code` and `message`. Constraint validation responses additionally include an
`errors` array of `{ "field": "...", "message": "..." }` entries, one per
violation; `field` is null for errors that do not belong to a specific field.
The top-level message is the first validation message. Malformed requests retain
the same top-level structure without field details. Unexpected controller errors
return a generic `INTERNAL_SERVER_ERROR` response without exception details.
Invalid bearer tokens return a JSON `UNAUTHORIZED` error with a generic message,
including on otherwise public endpoints.
Typical statuses include 400 for invalid input, 404 for a
missing resource, 409 for a duplicate registration, and 422 for insufficient
stock. Authentication and authorization errors are handled by Spring Security.

## Stock reservations and payment

Checkout deducts stock under database row locks, clears the cart and creates a
`PENDING_PAYMENT` order. Its response includes `expiresAt`; timestamps are local
server time. The order stores each item's unit price at checkout and calculates
its total from those prices, so later catalog price changes do not alter the order.
New orders default to `PENDING_PAYMENT` regardless of their construction path.
Existing `CREATED` orders are not migrated automatically; review their stock
reservations and payment history before deciding how to reconcile them.
Stock is reserved for 15 minutes by default. A scheduled cleanup
checks every minute, changes overdue orders to `EXPIRED`, and restores stock.
Payment also checks the deadline immediately. Payment started before expiry may
finish after it; while it is in progress, expiration does not release the stock.
Concurrent payment attempts to receive a conflict response. A rejected payment
marks the order `FAILED` and restores stock. An expired or failed order cannot
be paid, and retrying an already paid order does not charge it again.
An unsupported payment method also fails the order and restores its stock.
Payment service callers must not hold an existing transaction; the service
rejects such calls rather than retaining their database locks during payment.

An exception or application crash during payment can leave an order in
`PAYMENT_IN_PROGRESS`, with `payment_started_at` recording when it began. Its
outcome may be unknown, so it is not retried or expired automatically. Operators
must check the provider's actual outcome and reconcile the order and stock
manually; make sure the original attempt is no longer running first. There is
currently no administrative reconciliation interface.

Payment currently uses a simulated card gateway, not a real payment provider.
For orders created before expiry timestamps were introduced, the deadline is
the creation time plus the configured reservation duration. All application
instances must use synchronized clocks and the same local time zone.

| Environment variable | Default | Description |
|---|---|---|
| `ORDER_RESERVATION_DURATION` | `PT15M` | Positive ISO-8601 duration, e.g. `PT30M` |
| `ORDER_EXPIRATION_CHECK_INTERVAL` | `PT1M` | ISO-8601 cleanup interval, e.g. `PT30S` |
| `JWT_SECRET_KEY` | Generated in `dev`; otherwise required | Base64-encoded random key of at least 32 bytes |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | Required outside `dev` | External database connection |
| `CORS_ALLOWED_ORIGINS` | None outside `dev` | Comma-separated allowed browser origins |

Other settings are in `src/main/resources/application.yml` and
`src/main/resources/application-dev.yml`. Length checks do not prove key
randomness; use a secure random generator.

## Tests

```powershell
mvn test
```

Unit tests mock repositories and payment collaborators. Integration tests use
H2 and MockMvc for API validation, database transactions, reservations, payment
and concurrency scenarios.
