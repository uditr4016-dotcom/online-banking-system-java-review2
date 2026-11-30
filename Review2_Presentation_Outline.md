# Online Banking System — Review 2 presentation outline

Use real screenshots from the app after running it. Keep the sample-data notice visible and do not show real passwords or personal financial information.

1. **Project brief** — customer and admin roles; separate dashboards; account and transaction management; classroom prototype scope.
2. **Requirements and design** — customer and admin use cases; role-based navigation; inputs, outputs, and validation for transfers and profile changes.
3. **System structure** — browser interface → local Java HTTP server → role-checked routes → local sample-data store; show the project folder layout.
4. **Customer dashboard** — account overview, sample balance, recent transaction history, responsive phone view.
5. **Customer features** — transfer between sample accounts, history filtering/export, service information, profile/password update.
6. **Admin dashboard** — sample account counts, demo balance summary, activity chart, and latest transactions.
7. **User management and settings** — create/edit users and roles, pause/reactivate customer access, pause/resume sample transfers.
8. **Code quality and safety checks** — server-side role checks; amount and recipient validation; salted password hashes; exception responses; temporary test store.
9. **Testing evidence** — show the `PASS` output from `scripts/Test-VSCode.ps1`; explain sign-in, permissions, successful/blocked transfers, profile and admin-setting checks.
10. **Teamwork and extra work** — team contribution table completed with actual work; CSV reporting, password updates, responsive layouts, and demo transfer controls.
11. **Limits and next step** — fictional local data only; no live bank, deposits, withdrawals, loans or investments; database schema is a design reference, not the app's runtime database.

## Visual evidence to capture

- VS Code project tree and running server message.
- Customer overview at desktop and mobile widths.
- Customer transfer confirmation and updated demo balance.
- Admin overview, user management, transaction report, and transfer setting.
- Integration checks passing in the VS Code terminal.
