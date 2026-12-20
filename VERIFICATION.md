# Verification

Performed in the development workspace:

- Java source compilation with JDK 21 using Java 17 source/target settings: passed for both projects. A native JDK 17/Maven build was unavailable locally.
- Java built-in self-tests (JSON and form parsing, password hashing, input validation, eligibility rules and expense calculations): passed for both projects.
- JavaScript syntax checks with Node: passed for both projects.
- Local HTTP smoke tests: both servers started, served the HTML/CSS/JavaScript assets, returned HTTP 401 to an unauthenticated profile request, HTTP 404 for a missing path, and HTTP 403 for an invalid cross-site POST.
- MySQL connection failure path: clean HTTP 503 returned with setup guidance.

A MySQL server and Maven were not installed in the verification environment. End-to-end live persistence, login and application/transaction workflows were not tested against a real MySQL database. Follow the manual walkthroughs in each project's README on your machine. The included GitHub Actions workflow runs build/syntax/self-test checks after publication; it does not perform database integration tests.
