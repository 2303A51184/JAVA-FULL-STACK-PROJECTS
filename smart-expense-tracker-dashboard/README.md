# Smart Expense Tracker Dashboard

An expense and income management application with a Java HTTP server, JDBC/MySQL persistence, and HTML/CSS/JavaScript frontend. All monetary calculations use Java's BigDecimal rather than floating-point arithmetic.

## Features

- Register and sign in; salted PBKDF2 password hashes and session cookies.
- Create, view, edit and delete income or expense transactions.
- Add transaction categories, amounts, dates and optional notes.
- Filter by date range and category.
- Dashboard showing total balance, income, and expenses for the filtered selection.
- Category-wise spending visualization and transaction history.
- User-specific data access and JDBC prepared statements.

## Database design

```mermaid
erDiagram
    USERS ||--o{ TRANSACTIONS : owns
```

`schema.sql` creates the database, tables, monetary columns and user/date index. Java queries and validates records via JDBC; the browser displays JSON API results.

## Prerequisites

- JDK 17+
- Maven 3.9+
- MySQL 8+
- A web browser

## Run locally

1. Open a terminal in this project directory and create the database:

   ```bash
   mysql -u root -p < schema.sql
   ```

   Alternatively, execute the script using MySQL Workbench. Create a local app user with CRUD access to `expense_db.*` and a strong password.

   Example, as a MySQL administrator (replace the example password before running):

   ```sql
   CREATE USER 'expense_app'@'localhost' IDENTIFIED BY 'REPLACE_WITH_YOUR_OWN_PASSWORD';
   GRANT SELECT, INSERT, UPDATE, DELETE ON expense_db.* TO 'expense_app'@'localhost';
   ```

2. Set the database connection environment variables (do not commit passwords).

   **macOS / Linux / Git Bash:**

   ```bash
   export DB_URL=jdbc:mysql://localhost:3306/expense_db
   export DB_USER=expense_app
   read -s -p "Database password: " DB_PASSWORD; export DB_PASSWORD; echo
   ```

   **Windows PowerShell:**

   ```powershell
   $env:DB_URL = "jdbc:mysql://localhost:3306/expense_db"
   $env:DB_USER = "expense_app"
   $env:DB_PASSWORD = Read-Host "Database password" -MaskInput
   ```

3. Run the project:

   ```bash
   mvn compile exec:java
   ```

4. Open http://localhost:8081 in your browser. Create an account and add transactions. The server listens on localhost only; set `PORT` if needed.

## Suggested manual walkthrough

- Create an account with a unique email and password.
- Add an income of ₹10,000 (Salary).
- Add an expense of ₹500 (Food) and ₹1,500 (Rent).
- Confirm total income ₹10,000, expenses ₹2,000 and balance ₹8,000.
- Filter by Food; the displayed selection should show ₹500 in expenses (and no income).
- Remove the filter and edit the Food expense to ₹600. Confirm expenses ₹2,100 and balance ₹7,900.
- Delete the Food transaction; confirm balance ₹8,500.
- Register a second account and verify the first account's transactions are not visible.

## API

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | /api/register | Create account |
| POST | /api/login | Establish session |
| GET | /api/me | Current signed-in user |
| POST | /api/logout | Remove session |
| GET | /api/dashboard?from=&to=&category= | Filtered totals and transactions |
| POST | /api/transactions | Add transaction or update by id |
| POST | /api/delete | Delete transaction by id |

All form requests use URL-encoded fields; responses are JSON. Signed-in routes only access the current user's data.

## Tests

```bash
mvn compile exec:java -Dexec.args=--self-test
```

Built-in self-tests cover password hashing, URL encoding, JSON escaping, date and currency validation, income/expense totals and category aggregation. Test the MySQL integration manually using the walkthrough above.

## Project structure

```
src/main/java/App.java             Java backend, JDBC, HTTP routing and business logic
src/main/resources/web/index.html  Browser interface
src/main/resources/web/style.css   Responsive interface styling
src/main/resources/web/app.js      API requests and dashboard updates
schema.sql                        MySQL schema and index
pom.xml                           Maven dependencies and build
```

## Limitations

Educational, local-first implementation. Sessions are in memory; restarting clears them. No password recovery, multi-currency, recurring transactions or bank integrations. Do not store real sensitive financial data or deploy publicly without HTTPS, further authentication hardening and testing.
