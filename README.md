# Bookstore API

A Spring Boot REST API for a small online bookstore. Users can browse the book
catalogue, create an account, manage a shopping cart and place orders. The API
also includes JWT-based authentication and a payment flow with a simulated
card payment provider for local development.

## Tech stack

- Java 21
- Spring Boot 4.1.2
- Spring Web and Spring Data JPA
- Spring Security with JWT
- H2 for local development
- MapStruct and Lombok
- Springdoc OpenAPI / Swagger UI
- JUnit, Spring Boot Test and MockMvc

## Run locally

You will need Java 21 and Maven installed.

From the project root, run:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The application starts on:

```text
http://localhost:8181
```

The `dev` profile uses an in-memory H2 database and inserts a small set of
sample books when the database is empty. The data is cleared when the
application stops.

### H2 console

While the application is running, open:

```text
http://localhost:8181/h2-console
```

Use these connection details:

| Setting | Value |
|---|---|
| JDBC URL | `jdbc:h2:mem:bookstoredb` |
| User name | `sa` |
| Password | Leave blank |

## API documentation

Swagger UI:

```text
http://localhost:8181/swagger-ui/index.html
```

OpenAPI JSON:

```text
http://localhost:8181/v3/api-docs
```

The API routes use the `/api/v1` prefix.

## Available endpoints

| Method | Endpoint | Description | Authentication |
|---|---|---|---|
| POST | `/api/v1/auth/register` | Create an account | Not required |
| POST | `/api/v1/auth/login` | Log in | Not required |
| GET | `/api/v1/books` | Browse active books | Not required |
| GET | `/api/v1/cart` | View the current cart | Required |
| POST | `/api/v1/cart/items` | Add a book to the cart | Required |
| PUT | `/api/v1/cart/items/{bookId}` | Change the quantity of a cart item | Required |
| DELETE | `/api/v1/cart/items/{bookId}` | Remove a cart item | Required |
| POST | `/api/v1/orders` | Create an order from the cart | Required |
| GET | `/api/v1/orders` | List the current user's orders | Required |
| GET | `/api/v1/orders/{orderId}` | View an order | Required |
| POST | `/api/v1/orders/{orderId}/pay` | Pay for an order | Required |

After registering or logging in, use the returned JWT on protected endpoints:

```text
Authorization: Bearer <token>
```

### Example requests

Register a user:

```http
POST /api/v1/auth/register
Content-Type: application/json

{
  "username": "Alice",
  "email": "alice@example.com",
  "password": "password123"
}
```

Log in:

```http
POST /api/v1/auth/login
Content-Type: application/json

{
  "email": "alice@example.com",
  "password": "password123"
}
```

Add a book to the cart:

```http
POST /api/v1/cart/items
Authorization: Bearer <token>
Content-Type: application/json

{
  "bookId": 1,
  "quantity": 2
}
```

Update a cart item:

```http
PUT /api/v1/cart/items/1
Authorization: Bearer <token>
Content-Type: application/json

{
  "quantity": 3
}
```

Create an order:

```http
POST /api/v1/orders
Authorization: Bearer <token>
Idempotency-Key: checkout-001
```

Pay for an order:

```http
POST /api/v1/orders/1/pay?paymentMethod=VISA
Authorization: Bearer <token>
```

The supported payment methods are `MASTER` and `VISA` (case-insensitive).
Both currently use the simulated card provider. No real card details are
processed by this application.

## Checkout and payment behaviour

`Order` exposes guarded domain methods for starting, confirming, reconciling,
releasing and expiring payments instead of business-property setters. These
methods keep payment status, order status and payment metadata consistent.
Repeated confirmation of the same transaction is safe; a different transaction
cannot overwrite an already confirmed payment. Locking and stock restoration
remain transactional service responsibilities.

When an order is created, the application checks the cart and available stock,
reserves the required stock, creates the order and clears the cart. The order
starts with a pending payment status. Prices, book titles and authors are
copied to the order items so that later catalogue changes do not alter the
order history.

Stock is reserved for 15 minutes by default. If payment has not started before
the reservation expires, a scheduled task cancels the order and returns the
stock. Once payment starts, the reservation is kept while the payment result
is being confirmed.

The checkout endpoint accepts an optional `Idempotency-Key` header. Repeating
a checkout request with the same key for the same user returns the existing
order instead of creating another one.

Payment attempts are recorded before the provider is called. If the result is
uncertain, the application checks the provider again using the payment attempt
ID rather than starting another charge. The included simulated provider keeps
its state in memory, so it is intended for development and testing only.

## Configuration

The main configuration is in `src/main/resources/application.yml`.
Local development settings are in `src/main/resources/application-dev.yml`.

The default profile expects an external database and a JWT signing key.
The `dev` profile supplies the H2 settings and a temporary JWT key for local
use.

| Environment variable | Purpose |
|---|---|
| `SERVER_PORT` | HTTP port (default `8080`; `8181` in the `dev` profile) |
| `JWT_SECRET_KEY` | Base64-encoded JWT signing key; at least 32 decoded bytes |
| `DATABASE_URL` | JDBC URL for the default profile |
| `DATABASE_USERNAME` | Database user for the default profile |
| `DATABASE_PASSWORD` | Database password for the default profile |
| `CORS_ALLOWED_ORIGINS` | Comma-separated list of allowed browser origins |
| `ORDER_RESERVATION_DURATION` | How long an unpaid order reserves stock (default `PT15M`) |
| `ORDER_EXPIRATION_CHECK_INTERVAL` | How often expired orders are checked (default `PT1M`) |
| `PAYMENT_ATTEMPT_TIMEOUT` | Age after which an in-progress payment can be reconciled (default `PT5M`) |
| `PAYMENT_RECONCILIATION_CHECK_INTERVAL` | How often payment reconciliation runs (default `PT1M`) |

For local development, the `dev` profile generates a temporary JWT key if
`JWT_SECRET_KEY` is not set. Tokens signed with that temporary key will no
longer be valid after the application restarts. If you need tokens to survive
a restart, provide your own Base64-encoded key and keep it unchanged.

Do not use the `dev` profile in production. It enables the H2 console, sample
data, automatic schema updates and simulated payments.

## Build and tests

Build the application:

```bash
mvn clean package
```

Run the test suite:

```bash
mvn test
```

The tests include service-level tests and integration tests for authentication,
the book catalogue, cart operations, checkout, order expiry, payment handling
and concurrency scenarios.

## Before using this in production

This repository is set up for local development and testing. A production
deployment still needs a database-specific schema migration, the appropriate
database JDBC driver and a real implementation of the payment gateway
interface. The included payment provider is simulated and should not be used
to process real payments.

Keep secrets such as the JWT signing key and database credentials outside
source control. Use the same JWT key across application instances.
