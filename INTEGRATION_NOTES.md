# Guest auth and services integration checkpoint

> **Update (2026-12-04):** Integration with `keep-fixing/hoang_anh` (`83023ec`) is now completed on this branch. Team migrations `V8`–`V39` are preserved unchanged and the two guest/UI migrations below have been allocated to `V40` and `V41`. See [README.md](README.md) and [Hotel_Frontend/TODO-API.md](Hotel_Frontend/TODO-API.md) for current run instructions and status; the note below is kept as pre-merge history.

Branch: `feature/guest-auth-services`
Base: `bb4924c7c5f732a92f12cd94cdca28e220c4c739` (`main` checked on 2026-12-03, Asia/Bangkok).

## Scope

- Real login and registration with a role selector. Internal roles require email verification and Admin approval before login.
- Profile password change, session revocation, correct account navigation and effective business-role labels.
- Account-owned room and amenity history, filters, payment states and retained service cancellations.
- Real bank-transfer QR generated locally from environment configuration; transfer reconciliation is not implemented.
- Restored service booking and more visible navigation/actions using the existing brown/gold palette.
- Same-origin development API proxy, clearer connection errors and explicit local inventory/demo-account seed scripts.

## Integration target and known overlaps

At inspection, `keep-fixing/hoang_anh` was at `83023ec1a0dcb91461b28cf1cc6e702cabe7f749` (2026-12-03 12:02 +07:00), 34 commits ahead of this base. It already contains `fix/quang_anh`; merging both branches separately is unnecessary.

Review and reconcile both implementations of AuthService, AccountService, AuthController, AccountController, ChangePasswordRequestDTO and GlobalExceptionHandler. Keep both sets of relevant integration tests. Compare the password-change API contracts and staff account provisioning before combining them. This branch's approval workflow creates the linked business identity only after email verification and Admin approval.

There is a Flyway version collision:

| Version | This branch | Hoang Anh branch |
| --- | --- | --- |
| V14 | amenity_booking_history | account_profile_changes |
| V15 | role_registration_requests | room_description |

The inspected Hoang Anh branch continues through V39. Do not combine both V14/V15 pairs unchanged. On an isolated integration branch, allocate unused versions for the two migrations in this branch after rechecking the target head (V40/V41 were unused at inspection), update migration-related test expectations, and validate against a fresh integration database. This branch's existing local database has already applied its V14/V15; do not rename applied migrations and then start it against that database. Plan upgrades separately for any database that must retain its data.

## Validation completed

- AccountBookingIntegrationTest: 37 tests passed on an isolated embedded PostgreSQL database.
- Frontend production build passed.
- API error and VietQR tests: 14 passed during implementation.
- Browser checks covered five real login roles, incorrect-role rejection, responsive registration fields, and the full live registration -> local verification email -> Admin approval -> receptionist login flow.
- The account created only for browser QA was locked after validation.

## Local configuration

`.local/` and `Hotel_Frontend/.env.local` are ignored and excluded from this checkpoint. Database files, SMTP inbox contents, runtime secrets, screenshots and build output are not included.

Copy frontend configuration from `Hotel_Frontend/.env.example`. Supply the receiving bank account in your own local configuration to enable QR transfers. Local email uses Mailpit at `http://localhost:8025`; it does not deliver to an external inbox. Demo accounts require the explicit local seed script and are distinct from real registration.
