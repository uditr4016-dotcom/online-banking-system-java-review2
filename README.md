# Online Banking System — Java Web Project

A local classroom demonstration built with Java's built-in HTTP server and a responsive HTML, CSS, and JavaScript interface. It implements the customer and administrator flows in the GUVI project brief using fictional sample accounts. It is not connected to a bank and cannot move real money.

## Run it in VS Code

1. Install a JDK 17 or newer and Visual Studio Code with the **Extension Pack for Java**.
2. In VS Code, choose **File → Open Folder** and open this project folder.
3. Open the Terminal panel and run:

   ```powershell
   .\scripts\Run-VSCode.ps1
   ```

4. Open `http://127.0.0.1:8080` in a browser. Keep the VS Code terminal running; press **Ctrl+C** there to stop the server.

You can also use **Terminal → Run Task → Run Online Banking Demo**.

### Sample logins

| Role | Username | Password |
|---|---|---|
| Administrator | `admin` | `Admin123!` |
| Customer | `maya` | `Customer123!` |
| Customer | `arjun` | `Customer123!` |

These passwords are only for this local sample app. Do not reuse a real password here.

## Features

### Customer dashboard

- Account balance and recent activity.
- Transfers between the sample customers, with recipient and amount checks, confirmation, a ₹25,000 demo limit, and matching ledger entries.
- Search and CSV export for transaction history.
- Informational cards for loans, fixed deposits, and beginner investment learning.
- Profile name and email edits, plus a password change using salted PBKDF2 hashing.

### Administrator dashboard

- Sample account and activity metrics with a simple weekly activity chart.
- User creation, profile editing, role changes, and customer pause/reactivation.
- Transaction monitoring with search and CSV report export.
- A system setting that pauses or resumes sample transfers.

### Project quality and teamwork

- Small Java server, data model, validation, and browser interface kept in separate files.
- Role checks are enforced in the server API; UI-only hiding is not used as access control.
- Session cookies are HttpOnly and SameSite, demo passwords are salted hashes, and stored data is excluded from Git.
- Automated integration checks cover sign-in, role access, transfers, balance updates, customer pause/reactivation, role updates, password changes, and transfer settings.
- `TEAM_CONTRIBUTIONS.md` gives the team a place to record real work and review evidence. Fill it in with your teammates; it is intentionally not prefilled with invented contributions.

## Run the integration checks

From the VS Code terminal:

```powershell
.\scripts\Test-VSCode.ps1
```

The checks launch a separate server on port 18989 with a fresh temporary data file, then remove that test data. The regular demo saves its sample state at `.bank-demo/state.bin`; `.gitignore` keeps it out of source control. Remove that file only if you want the app to reset its sample balances and users.

## Project map

```text
src/main/java/edu/guvi/banking/BankApp.java     HTTP routes, roles, validation, storage
src/main/resources/web/index.html              App entry point
src/main/resources/web/app.js                  Customer and administrator screens
src/main/resources/web/styles.css              Responsive styles
src/test/java/edu/guvi/banking/IntegrationChecks.java
database/schema.sql                            Relational MySQL design reference
scripts/Run-VSCode.ps1                         Compile and run locally
scripts/Test-VSCode.ps1                        Compile and run integration checks
TEAM_CONTRIBUTIONS.md                          Team evidence template
```

The running classroom app stores fictional data in a local Java-serialized file so it can run without downloading a database driver. `database/schema.sql` documents how the same customer/account/transaction data can be represented relationally; it is a design reference and is not connected to this demo runtime.

## Project limits

This is a learning prototype, not a banking product. It binds only to the local computer. It has no bank connection, real account numbers, real money, production database, deposits, withdrawals, investment execution, or real loan services. The sample admin login is intentionally public in this README for a local demo; remove or replace sample credentials before deploying anywhere. Do not expose the server to the internet.
