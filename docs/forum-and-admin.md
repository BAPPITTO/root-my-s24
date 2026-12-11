# Forum and Server Admin Panel

> **As of 2026-11-22: the forum has migrated to Discuz! X3.5 (`https://blog.nanoturtle.cn/forum/`).**
> This document describes the former custom forum (retained at `/rms24_api/forum.php` for archival/rollback purposes).
> The App entry point is unchanged; `forum_gate.php` now returns `/forum/sso.php?t=<ticket>` for automatic Discuz login.
> See [discuz-deployment.md](discuz-deployment.md) for migration details.

> Updated: 2026-09-28
> Related files: `server/forum_gate.php`, `server/forum.php`, `server/forum_db.php`, `announce.php`, and `admin.php` on the server (not checked in)

This document describes the RootMyS24 forum's **access design, data structure, moderation process**, and admin panel.
The guiding principle: **there must be no secrets in the APK**—if an open-source project's "password" is included in the client, decompiling it makes the password public.

---

## 1. Access design: password → short-lived ticket → session

```
App (About → Forum)            Server                       Browser/WebView
  │ Enter password             │                              │
  ├── POST forum_gate.php ────►│ Compare HMAC(password) with stored value
  │                            │ Rate limit: 20 attempts per 10 minutes per IP + install ID
  │◄── {ok, url: forum.php?t=} ─┤ Ticket = b64(payload).HMAC  │
  │                            │                              │
  ├───── Open this URL (WebView)──────────────────────────────►│
                                                              │ Verify signature locally (same hmac_key)
                                                              │ Issue session cookie rms24f (12-hour sliding expiry)
```

| Element | Description |
|---|---|
| Password storage | The server stores only `hash_hmac('sha256', password, hmac_key)`, never the plaintext; changing the password does not require a release |
| Ticket | `base64url({"exp":…,"i":"<first 12 chars of install hash>"}).HMAC`, 30 minutes by default |
| Session cookie | `rms24f`, same structure as the ticket, with a 12-hour sliding renewal—prevents users from being logged out when the ticket expires in WebView |
| Rate limiting | Password checks are rate-limited per IP + install ID; posts are additionally rate-limited by both ID and IP |
| Identity | Anonymous ID = `i` in the ticket (not reversible); users may enter a separate nickname when posting |
| Offline client-side validation | **Not implemented**—that would put a brute-forceable verifier in the APK |

Deploy `forum_secret.php` (run once on the server; replace the password with your own):

```bash
php -r '$t="your-password"; $k=bin2hex(random_bytes(32));
  file_put_contents("forum_secret.php", "<?php\nreturn [\n  \"token_hash\" => \"".hash_hmac("sha256",$t,$k)."\",\n  \"hmac_key\" => \"$k\",\n  \"ticket_ttl\" => 1800,\n  \"session_ttl\" => 43200,\n];\n");
  echo "ok\n";'
```

Store database credentials separately in `db_secret.php` (`forum_db.php` reads this first, then `forum_secret.php['db']`):

```php
<?php
return [
  'dsn'  => 'mysql:host=127.0.0.1;port=3306;dbname=rootmys24;charset=utf8mb4',
  'user' => '…',
  'pass' => '…',
];
```

Set both files to **chmod 600** and do not add them to the repository.

---

## 2. Data structure (tables are created automatically on first access)

| Table | Purpose | Key fields |
|---|---|---|
| `forum_users` | Accounts | Unique `username`, `pass_hash` (`password_hash`), `role`, `banned`, `bio`, `token_version`, counters |
| `forum_threads` | Threads | `topic` category, `user_id` (nullable = anonymous), moderation flags `pinned/locked/hidden`, `views`, `likes`, `posts` |
| `forum_posts` | Posts | `thread_id`, `user_id`, `body` (plain text), `likes`, `hidden`, `ip_hash` (abuse prevention only) |
| `forum_likes` | Likes | `(post_id, user_id)` primary key; the unique constraint prevents duplicate likes |
| `forum_bans` | Anonymous ID bans | Unique `install_hash` + `reason` |
| `forum_rate` | Rate-limit counters | `bucket`, `rkey`, `created_at` |

Tables are created idempotently by `rms24_schema()`: **deployment = upload files**; no manual SQL execution is required.

---

## 3. User system

Two identity layers coexist: the **access layer** (password ticket, determines "whether you can enter") and the **account layer** (username and password, determines "who is speaking").

| Capability | Description | Implementation notes |
|---|---|---|
| Registration | Requires a password ticket; usernames are 2–16 characters (Chinese characters, letters, digits, `_`, or `-`; not digits only; reserved words are rejected) | `password_hash(PASSWORD_DEFAULT)`, password 6–72 characters |
| Login / logout | Login state = HMAC-signed `rms24u` cookie (30 days) | payload `{uid, tv, exp}`, where `tv` = `token_version` |
| Force logout | Admin selects "Force logout" or user changes password → `token_version + 1` | Old cookies become invalid immediately; no server-side session table needed |
| Bans | After an admin ban, **login is rejected** (with a reason); browsing remains available while logged out | A separate ban type uses anonymous IDs (`forum_bans`) |
| Nickname and avatar | Displays the username; avatar hue + initial are derived from the username (no external resources or upload required) | `forum_avatar()` |
| Profile | `?v=u&id=N` public profile: bio, join date, thread/post/like counts, recent threads and replies | `?v=me` is the user's own settings page |
| Likes | Each account can like each post at most once and can undo the like | `forum_likes` unique key + denormalized counter field |
| Self-service | Users can delete their own threads/replies (soft-hidden to preserve thread continuity and moderation records) | Requires the user to be logged in and be the author |
| Anonymous posting | Logged-out users can post as "Anonymous xxxxxxxx" (first 8 chars of the install hash, not reversible) | Backward-compatible with old data: a null `user_id` means anonymous |

**The first registered account automatically becomes an admin** (so a solo site owner can use the site immediately); subsequent registrations are ordinary users.

## 3. Security and abuse prevention

- **XSS**: Rendering first escapes the entire input, then applies a very small Markdown subset (fenced code blocks, `inline code`, **bold**,
  *italic*, > blockquotes, links, line breaks); raw HTML is never allowed through. Titles/nicknames are passed through `strip_tags` and length-limited
  (titles 4–80, body 4–8000).
- **CSP**: `script-src 'nonce-…'` (random per request), so there are **no inline event attributes** on the page—delete confirmations,
  dropdown navigation, etc. are handled by nonce-bearing scripts.
- **CSRF**: Hidden field `csrf = HMAC('csrf|' + install ID)`; writes occur only after validation (ban status is checked first
  to avoid giving banned users a misleading `badcsrf` response).
- **Duplicate submissions**: All write operations use POST → 302 redirect (PRG), so refreshing does not submit a post again.
- **Rate limiting**: The same ID cannot create threads more than once every 20 seconds or replies more than once every 15 seconds; limits are 6 threads/hour
  and 40 replies/hour, with additional per-IP limits (`forum_rate` applies across processes).
- **Response headers**: `X-Frame-Options: DENY`, `Content-Security-Policy: default-src 'none'`,
  `Referrer-Policy: no-referrer`、`X-Content-Type-Options: nosniff`、`Cache-Control: no-store`。

---

## 4. Admin panel (`admin.php`, server-side only)

- **Design system**: a set of CSS tokens (dark by default, switches to light based on system preference), sticky top bar + sticky section navigation
  (highlights the current section while scrolling), consistent styles for cards/tables/collapsible sections/pill labels, responsive on narrow screens.
- **All existing features retained**: run-log list and filters, log details, firmware/model statistics, visitor-source map
  (switch between Tianditu/OSM), country/region distribution, announcement management (directly edits `announcements.json`, no App release needed),
  feedback, and suspicious-activity audits.
- **Forum management (new `#forum` section)**:
  - Overview: thread count / post count / added today / hidden / bans
  - Filters: search by title or install ID; filter by All/Normal/Hidden/Locked/Pinned; pagination
  - Thread actions: pin, lock, hide, delete (including replies)
  - Per-post moderation: view all posts in a thread (including hidden ones); hide/restore/delete individual posts or ban the associated ID
  - Ban list: view and unban; manual bans also write an `abuse_events` entry
  - **User management (`#users` collapsible section)**: account list (search by username; filter by All/Banned/Admin),
    ban/unban (with reason), promote to admin/demote to regular user, **force logout** (increment `token_version`),
    delete account (its threads and replies remain anonymous; discussion history is preserved)
- All moderation actions use POST + PRG; results appear in a notice at the top of `#forum`.

---

## 5. Self-hosting checklist

```
rms24_api/
├── forum_gate.php      # Password gate (API)
├── forum.php           # Forum page
├── forum_db.php        # Data layer and table creation
├── forum_secret.php    # Password hash + hmac_key (600; do not check in)
├── db_secret.php       # Database credentials (600; do not check in)
├── announce.php        # Announcement API
├── announcements.json  # Announcement content (editable in admin panel)
└── admin.php           # Admin panel (not included in this repository; contains database credentials and admin token)
```

No changes are needed in the App: `Forum.kt` only calls `forum_gate.php` and opens the returned URL,
so changing the forum engine/layout does not affect the client.
