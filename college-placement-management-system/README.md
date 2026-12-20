# College Placement Management System

A full-stack campus placement application with a Core Java HTTP backend, JDBC prepared statements, MySQL relational storage and a responsive HTML/CSS/JavaScript interface.

## Features

- Student registration and login; passwords stored with salted PBKDF2.
- Student academic profile (roll number, branch, CGPA, backlogs, graduation year).
- Browse job listings and view company, CTC, deadline and eligibility requirements.
- Server-side eligibility checks for CGPA, branch, backlogs, graduation year and deadline.
- Apply for eligible openings; duplicate applications prevented by a database constraint.
- View application status, from applied to selected or rejected.
- Admin-only dashboard for managing company details, posting/updating jobs, viewing student records and changing application status.

## Database design

```mermaid
erDiagram
    USERS ||--o| STUDENTS : has
    STUDENTS ||--o{ APPLICATIONS : submits
    COMPANIES ||--o{ JOBS : posts
    JOBS ||--o{ APPLICATIONS : receives
```

`schema.sql` defines these tables and their foreign keys. Java handles the business rules; JDBC connects the application to MySQL. The UI uses fetch requests to the same-origin Java API.

## Prerequisites

- JDK 17 or higher
- Maven 3.9+
- MySQL 8+
- A web browser

## Run locally

1. Open a terminal inside this project directory. Run the SQL script using a MySQL account permitted to create the database:

   ```bash
   mysql -u root -p < schema.sql
   ```

   Alternatively, open the script in MySQL Workbench and execute it. Create a local app account using your own password, and grant it CRUD access to `placement_db.*`.

   Example, as a MySQL administrator (replace the example password before running):

   ```sql
   CREATE USER 'placement_app'@'localhost' IDENTIFIED BY 'REPLACE_WITH_YOUR_OWN_PASSWORD';
   GRANT SELECT, INSERT, UPDATE, DELETE ON placement_db.* TO 'placement_app'@'localhost';
   ```

2. Set credentials in your terminal (do not commit passwords):

   **macOS / Linux / Git Bash:**

   ```bash
   export DB_URL=jdbc:mysql://localhost:3306/placement_db
   export DB_USER=placement_app
   read -s -p "Database password: " DB_PASSWORD; export DB_PASSWORD; echo
   ```

   **Windows PowerShell:**

   ```powershell
   $env:DB_URL = "jdbc:mysql://localhost:3306/placement_db"
   $env:DB_USER = "placement_app"
   $env:DB_PASSWORD = Read-Host "Database password" -MaskInput
   ```

3. Create your administrator once. Set a unique email and strong password using environment variables.

   **macOS / Linux / Git Bash:**

   ```bash
   export ADMIN_EMAIL=admin@example.test
   read -s -p "Admin password: " ADMIN_PASSWORD; export ADMIN_PASSWORD; echo
   mvn -q compile exec:java -Dexec.args=--init-admin
   unset ADMIN_PASSWORD
   ```

   **Windows PowerShell:**

   ```powershell
   $env:ADMIN_EMAIL = "admin@example.test"
   $env:ADMIN_PASSWORD = Read-Host "Admin password" -MaskInput
   mvn -q compile exec:java '-Dexec.args=--init-admin'
   Remove-Item Env:ADMIN_PASSWORD
   ```

4. Run the application:

   ```bash
   mvn compile exec:java
   ```

5. Visit http://localhost:8080 in your browser. Register a student, or log in using your administrator account. Admin can create a company and job opening; students can apply if they satisfy its conditions.

Change the port by setting `PORT`. The server listens on localhost only. Keep the terminal running while using the app.

## Suggested manual walkthrough

- As admin, create a sample IT company with a job opening for CSE, minimum CGPA 7.0, zero backlogs, year 2027 and a future deadline.
- Register a student with CGPA 9.0, CSE, 2027 and zero backlogs. Expect the job to appear as eligible.
- Apply to the job. It should be marked Applied; attempts to apply again are rejected.
- Sign in as admin, select the application and update its status to SHORTLISTED.
- Sign back into the student account and confirm that status.
- Register or edit a student with one backlog. Confirm they cannot apply to a different zero-backlog opening.
- Attempt to visit an admin endpoint as a student; the server should deny access.

## API

| Method | Endpoint | Access |
| --- | --- | --- |
| POST | /api/register, /api/login | Public |
| GET | /api/me | Signed in |
| POST | /api/logout | Signed in |
| GET/POST | /api/profile | Student |
| GET | /api/jobs | Signed in |
| POST | /api/apply | Student |
| GET | /api/applications | Student (own), Admin (all) |
| GET/POST | /api/admin/companies | Admin |
| POST | /api/admin/jobs | Admin |
| GET | /api/admin/job-detail?id=... | Admin |
| GET | /api/admin/students | Admin |
| POST | /api/admin/status | Admin |

All form requests use URL-encoded fields, and API responses are JSON.

## Tests

```bash
mvn compile exec:java -Dexec.args=--self-test
```

The built-in self-tests cover input validation, JSON and URL encoding, password hashing, and job eligibility including backlogs, branch and deadlines. MySQL integration paths require a running MySQL server and must be manually verified with the walkthrough above.

## Project structure

```
src/main/java/App.java             Java backend, JDBC, HTTP routing and core logic
src/main/resources/web/index.html  Browser interface
src/main/resources/web/style.css   Responsive interface styling
src/main/resources/web/app.js      API requests and interaction
schema.sql                        MySQL schema
pom.xml                           Maven dependencies and build
```

## Limitations

Educational, local-first implementation. Sessions are in memory and restart clears them. It does not include email verification/password recovery, external company login, a production server or HTTPS deployment. Use fake demonstration data only; do not treat it as production-ready.
