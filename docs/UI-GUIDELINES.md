# UI Design Guidelines (Read Before Changing the Interface)

> The sole purpose of this document is to **avoid guessing corner radii and dimensions every time the UI changes**.
> All values come from the current code (`ui/theme/Theme.kt` + `ui/components/*` + `ui/screens/*`).
> Follow the values below when changing the UI; do not make up a value such as `16.dp`.

## 0. Three non-negotiable rules

1. **Use only the defined corner-radius scale**: `8 / 12 / 20 / 28 / 32` (see below). Any other value must be justified in the PR.
2. **Each `GroupedRow` may contain only one `ListItem`** — it is `Surface { content() }`, and the Surface contains a `Box`; placing two children will make them **overlap** (this happened in 2026-11: two text rows overlapped on the settings page).
3. **Use only multiples of 4 for spacing** (2/4/8/12/16/20/24); 6/10/14 are allowed only in compact inline layouts, such as text blocks inside a card.

## 1. Corner-radius scale

`MaterialTheme.shapes` is already defined in the theme (`ui/theme/Theme.kt`). **Prefer tokens in code instead of raw dp values**:

- Cards / bubbles → `MaterialTheme.shapes.medium`
- Small hint blocks / chips → `MaterialTheme.shapes.small`
- Search box → `MaterialTheme.shapes.large`
- Bottom panel → `MaterialTheme.shapes.extraLarge`

Raw dp values are still allowed in **only four cases** (all described in the table and §1.1/§1.2):
① the corner-radius formula for connected row cards (20→4); ② Markdown code blocks, 4/6; ③ 16 for a 72dp icon background; ④ badges, 8/10.

| Token | Value | Use |

| Token | Value | Use |
|---|---|---|
| `shapes.extraSmall` | **8 dp** | Small labels, code blocks, and inline Markdown elements |
| `shapes.small` | **12 dp** | Hint / description blocks (such as compatibility-range hints on the model page) |
| `shapes.medium` | **20 dp** | **Default for cards** (announcement cards, Snackbars, list containers, settings cards) |
| `shapes.large` | **28 dp** | Large containers: search box (pill shape), bottom panel |
| `shapes.extraLarge` | **32 dp** | Top corners of full-screen / half-screen sheets |

### 1.1 "Joint" corner radii for cards made of rows

List cards are not one solid block; they use **one `Surface` per row**, with `index/count` used to create the larger corner radii:

| Position | Top radius | Bottom radius |
|---|---|---|
| First row (`index == 0`) | 20 dp | 4 dp |
| Middle row | 4 dp | 4 dp |
| Last row (`index == count - 1`) | 4 dp | 20 dp |
| Single-row card (`count == 1`) | 20 dp | 20 dp |

```kotlin
private fun GroupedRow(index: Int, count: Int, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(
        topStart = if (index == 0) 20.dp else 4.dp,
        topEnd   = if (index == 0) 20.dp else 4.dp,
        bottomStart = if (index == count - 1) 20.dp else 4.dp,
        bottomEnd   = if (index == count - 1) 20.dp else 4.dp,
    )
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) { content() }
}
```

**The caller sets row spacing**: `Arrangement.spacedBy(4.dp)` (used in 17 places globally; do not use 6/8 instead).

### 1.2 Corner radii not controlled by MaterialTheme

| Element | Radius | Description |
|---|---|---|
| App icon / avatar background | 16 dp (for a 72 dp icon) | `.clip(...)` in `AboutScreen` and `DonateScreen` |
| Small badge / status pill | 10–12 dp | Status labels on the model page |
| Code block / inline code | 4–6 dp (Markdown) | `ui/components/Markdown.kt` |
| Toast / Snackbar bubble | 20 dp | `VectorSnackbar` |
| Status badge / chip | 8–12 dp | `TestStateChip` uses 8 dp (`shapes.extraSmall`); label-style elements use 10–12 dp |

## 2. Dimensions and spacing

### 2.1 Page layout

| Item | Value | Notes |
|---|---|---|
| Page horizontal padding | **16 dp** | Used by `padding(horizontal = 16.dp)` in 25 places; this is the default |
| Between sections | 16 dp (`SectionLabel` includes `top = 16.dp`) | |
| Between cards | 4–8 dp | 4 dp between rows in the same card; 8 dp between separate cards |
| Inside cards | 16 dp horizontally; 10–12 dp vertically | Use the `ListItem` default where applicable |
| Bottom list spacing | 24 dp | `Spacer(Modifier.height(24.dp))` |

### 2.2 Component dimensions

| Component | Dimension |
|---|---|
| Touch target | **≥ 48 dp** (`IconButton`, `Switch`, and row height all meet this; do not reduce row height below 40) |
| Single-line `ListItem` | 56 dp by default; ≈ 72 dp with `supportingContent` |
| Inline icon | **20 dp** (`AnnouncerCard`) or **24 dp** (`ListItem.leadingContent`) |
| Empty-state / header icon | 72 dp |
| Search box | 56 dp high, **28 dp** corner radius (pill shape) |
| `FilterChip` | Material default (32 dp high), horizontal `spacedBy(8.dp)` |
| Segmented selection | Combine `FilterChip`s (the repository's Material3 version cannot resolve `SegmentedButton` because of an experimental API) |
| `Switch` | Use the Material default; do not customize its dimensions |

### 2.3 Text

| Use | Style |
|---|---|
| Page title (Banner main title) | `headlineMedium` |
| Page subtitle | `bodyMedium` + `onSurfaceVariant` |
| Section label (`SectionLabel`) | `titleSmall` + **`colorScheme.primary`**, `padding(top = 16.dp, bottom = 4.dp)` |
| Card title | `bodyLarge` (`ListItem` default) |
| Card description | `bodyMedium` + `onSurfaceVariant` |
| Supporting / status text | `labelSmall` or `bodySmall` + `onSurfaceVariant` |
| Monospaced text (version / hash) | `VectorMono` (`ui/theme`) |

## 3. Colors

- **Use only `MaterialTheme.colorScheme.*`**; do not hardcode `Color(0xFF...)` (the theme supports dynamic colors, AMOLED, and custom seed colors).
- Card background: `surfaceContainer`; rows inside a card (`GroupedRow`) use `cardRowColors = ListItemDefaults.colors(containerColor = Color.Transparent)` to avoid stacking two color blocks.
- Selected state: `secondaryContainer` (panels) / `primaryContainer` (emphasis cards).
- Errors / warnings: `errorContainer` + `onErrorContainer`.
- Disabled / secondary: `onSurfaceVariant`.

## 4. Standard components (use directly; do not rewrite)

| Component | File | Description |
|---|---|---|
| `BannerHeader` | `ui/components/BannerHeader.kt` | Page-top title: `headlineMedium` + `bodyMedium`, `vertical = 20.dp, horizontal = 4.dp` |
| `AnnouncerCard` | `ui/components/AnnouncerCard.kt` | Announcement card: 20 dp radius, `spacedBy(8.dp)`, 20 dp icon |
| `VectorAlertDialog` | `ui/components/VectorAlertDialog.kt` | Standard dialog |
| `VectorSnackbar` | `ui/components/VectorSnackbar.kt` | 20 dp-radius bubble |
| `SectionLabel` | Private to each Screen | See §2.3; copy this implementation for new pages instead of introducing a new style |
| `GroupedRow` | Private to each Screen | See §1.1; **one row per group** |

## 5. Common mistakes (all have occurred in this repository)

1. ❌ Put two `ListItem`s in one `GroupedRow` → **the two rows overlap**. Split them into two `GroupedRow`s.
2. ❌ Use `RoundedCornerShape(16.dp)` for a card → cards use **20 dp**; 16 is only for icon backgrounds.
3. ❌ Use `spacedBy(6.dp)` / `spacedBy(10.dp)` between rows → use **4 dp** consistently.
4. ❌ Set page padding to 12/14/24 → the default is **16 dp**; use 12 only for unusually narrow layouts.
5. ❌ Stack content in a `Box` for ordering rather than alignment → always use `Column` when content must flow in order.
6. ❌ Hardcode colors → use `colorScheme` (otherwise colors may be wrong in dark mode / AMOLED).
7. ❌ Use `SegmentedButton` (unavailable with this repository's Material3 version) → use `FilterChip`.

## 6. Checklist before changing the UI

- [ ] Are all corner radii from the §1 table, with no new values?
- [ ] Does each `GroupedRow` contain only one row, with `index/count` matching its card?
- [ ] Are spacings multiples of 4, with 16 dp horizontal page padding?
- [ ] Do all colors use `MaterialTheme.colorScheme`?
- [ ] Do new components reuse `BannerHeader` / `SectionLabel` / `GroupedRow`?
- [ ] Check on a real device: is anything truncated or overlapping in dark mode + AMOLED + large text (`fontScale 1.3`)?

## 7. Related files

```
app/src/main/kotlin/cn/nanoturtle/rootmys9280/manager/ui/
├── theme/Theme.kt            # Shapes / color schemes / dynamic colors / AMOLED
├── theme/Type.kt             # Typography and VectorMono
├── components/               # BannerHeader / AnnouncerCard / VectorSnackbar / Markdown ...
├── screens/home|rootflow|settings|about|logs|wiki|donate|feedback|onboarding/
└── firmware/FirmwareSelectActivity.kt
```
