# Expense Ledger API

A Java 21 REST API for tracking personal expenses. Users register, sign in, and manage their own records. The project uses Spring Boot, Spring Security, PostgreSQL, and Flyway.

## Run locally

### Without Docker

With JDK 21 and a running PostgreSQL instance, create a database and set its connection details. Run these commands from the project root with your database credentials.

```sh
export DB_URL='jdbc:postgresql://localhost:5432/expense_ledger'
export DB_USER='your_database_user'
export DB_PASSWORD='your_database_password'
./mvnw spring-boot:run
```

With the same environment variables, you can also build and run the executable JAR.

```sh
./mvnw -DskipTests package
java -jar target/expense-ledger-0.1.0.jar
```

Flyway applies database migrations on startup. Open [Swagger UI](http://localhost:8080/swagger-ui.html) once the API starts. Use `mvnw.cmd` in Windows Command Prompt.

### With Docker

With Docker and the Compose plugin installed, run the following commands from the project root.

```sh
cp .env.example .env
docker compose up --build -d
curl --fail --retry 10 --retry-connrefused http://localhost:8080/actuator/health
```

The API listens on `http://localhost:8080`. Flyway applies the database migration on startup. PostgreSQL data persists in a Docker volume. Stop the services with `docker compose down`.

## API

Send JSON for registration, login, and expense writes. Protected routes require `Authorization: Bearer <accessToken>`.

Open [Swagger UI](http://localhost:8080/swagger-ui.html) to browse and try the endpoints. Register and sign in under **Authentication**, copy the returned `accessToken`, then paste it into **Authorize** without the `Bearer` prefix. The OpenAPI description is available as [JSON](http://localhost:8080/v3/api-docs) and [YAML](http://localhost:8080/v3/api-docs.yaml).

| Method | Route | Success | Behavior |
| --- | --- | --- | --- |
| POST | `/api/v1/auth/register` | 201 | Creates an account with an email and password |
| POST | `/api/v1/auth/login` | 200 | Returns `accessToken`, `tokenType`, and `expiresAt` |
| POST | `/api/v1/auth/logout` | 204 | Revokes the token used for this request |
| POST | `/api/v1/expenses` | 201 | Creates an expense and returns its URL in `Location` |
| GET | `/api/v1/expenses?page=0&size=20` | 200 | Lists the caller's expenses in date order, newest first |
| GET | `/api/v1/expenses/{id}` | 200 | Returns one expense |
| PUT | `/api/v1/expenses/{id}` | 200 | Replaces all editable fields and keeps the expense ID |
| DELETE | `/api/v1/expenses/{id}` | 204 | Deletes one expense |
| GET | `/actuator/health` | 200 | Reports application and database health |

Registration requires a valid email and a password of 12–128 characters. Emails are case-insensitive. Login tokens expire after one hour. Page numbers start at zero. Page size ranges from 1 to 100. List responses contain `items`, `page`, `size`, and `hasMore`. Expenses on the same date are ordered by descending ID.

Amounts are positive, with up to 10 integer digits and 2 decimal places. Supported currencies are `EUR`, `GBP`, and `USD`. Categories are `FOOD`, `TRANSPORT`, `HOUSING`, and `OTHER`. Use an ISO date for `spentOn` and a nonblank description of at most 200 characters.

Validation errors return 400, with field-level `violations` for invalid request bodies. Duplicate registration returns 409. Missing or invalid bearer credentials return 401 with a `WWW-Authenticate` header. An expense ID that is missing or belongs to another account returns 404.

### Try the full flow

The following example uses `curl` and `jq`.

```sh
BASE=http://localhost:8080/api/v1
EMAIL="demo-$(date +%s)@example.com"
CREDENTIALS=$(jq -nc --arg email "$EMAIL" '{email:$email,password:"demo-password-2027"}')

curl --fail-with-body -sS "$BASE/auth/register" \
  -H 'Content-Type: application/json' -d "$CREDENTIALS"

TOKEN=$(curl --fail-with-body -sS "$BASE/auth/login" \
  -H 'Content-Type: application/json' -d "$CREDENTIALS" | jq -er '.accessToken')

ID=$(curl --fail-with-body -sS "$BASE/expenses" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"amount":12.50,"currency":"GBP","category":"FOOD","spentOn":"2026-08-03","description":"Lunch"}' \
  | jq -er '.id')

curl --fail-with-body -sS "$BASE/expenses/$ID" -H "Authorization: Bearer $TOKEN"

curl --fail-with-body -sS -X PUT "$BASE/expenses/$ID" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"amount":14.20,"currency":"GBP","category":"FOOD","spentOn":"2026-08-03","description":"Lunch and coffee"}'

curl --fail-with-body -sS -X DELETE "$BASE/expenses/$ID" -H "Authorization: Bearer $TOKEN"
curl --fail-with-body -sS -X POST "$BASE/auth/logout" -H "Authorization: Bearer $TOKEN"
```

## Design

- Packages follow the two features, `auth` and `expense`. Controllers handle HTTP and request validation, services coordinate operations, and repositories own SQL and row mapping.
- Expenses use Java `BigDecimal` and PostgreSQL `numeric(12, 2)`. Writes bind parameters, and every expense query scopes rows by account ID. Update and delete check ownership in the same statement that changes the row.
- Passwords use salted PBKDF2 hashes. Spring Security authenticates opaque bearer tokens through a PostgreSQL session lookup. The database stores only each token's SHA-256 digest, so signing out can revoke the current session immediately. A periodic job removes expired sessions.

## Verify

Run with JDK 21 and Docker. Testcontainers starts a disposable PostgreSQL 17 database. The tests call the real HTTP server and cover registration, login, expiry, logout, CRUD, validation, pagination, and access isolation between users.

```sh
./mvnw verify
```

To use an existing PostgreSQL server, create a dedicated test database and set `TEST_DB_URL`, `TEST_DB_USER`, and `TEST_DB_PASSWORD` before running the same command. Tests migrate and write to that database.
