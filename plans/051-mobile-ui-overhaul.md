# 051 · Mobile UI overhaul: three tabs, one visual language

## Status

DONE · P1 · Effort L · Risk MED · UI · Planned at `2898e0ad2`, 2026-12-31.

| Step | What | Status |
|---|---|---|
| 1 | Colours and shared building blocks | DONE, `e5b39d391` |
| 2 | Three tabs, contextual top bar, search from the header | DONE, `23019ea71` |
| 3 | Settings as a tab, on both apps | DONE, `23019ea71` |
| 4 | Subscriptions | DONE, `8c10b4205` |
| 5 | Library, Downloads, Watch history, Playlist | DONE, `0840fddae` |
| 6 | Players and video page | DONE, `00672547d` |
| 7 | Copy, accessibility and motion | DONE, `d7723d768` |

One commit per step, each after `./tools/quality/gate.sh fast` and then `full` pass. Every step re-records goldens: open the compare images before recording. **Ask the user before every push.**

Paths below are in `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/` unless they start with a module name. Everything there reaches Desktop too.

## Audit

Method: read the shared UI and both hosts, and looked at the committed goldens in light, dark, double font size and tablet. No device was used. Performance was judged from the code, not measured.

| Dimension | Score | Main finding |
|---|---|---|
| Accessibility | 2/4 | Previous/next in the audio player have no label; dark accent text is 4.03:1 |
| Performance | 3/4 | Lists are lazy, keyed and typed; not profiled |
| Appearance and theming | 2/4 | Android drops part of the palette |
| Platform conformance | 2/4 | No screen titles, no back arrow, stacked FABs |
| Adaptivity | 3/4 | Rail, sidebar and large text work; four tab labels truncate at double font size |
| **Total** | **12/20** | Acceptable: sound structure, inconsistent surface |

### P1

1. **Android doesn't get the real palette.** `app/.../ui/compose/AppTheme.kt:27` copies some theme colours over Material's stock scheme and leaves out `surfaceContainerLow`, `surfaceContainerLowest`, `outlineVariant`, `secondary`, `tertiary` and others. Every top bar, the bottom bar, the player panels and all dividers use those, so they should come out in stock lavender-grey next to cream. The goldens can't show it: previews use `tubikLightScheme` directly. Found by reading; not seen on a device.
2. **No screen says where you are.** `navigation/TopBar.kt:112` shows "Tubik" on every screen. On Android, `AbstractPlayerHostActivity.kt:80` never sets `canGoBack`, so Channel, Playlist, Watch history and Downloads have no back arrow either.
3. **Subscriptions starts with a wall of controls.** Top bar, a wide "Subscriptions" button, a Videos/Episodes switch and a chip row take about 230 dp before the first video, and about 380 dp while updating with the "All caught up" notice. The "Subscriptions" button looks like a selected tab but opens the channel list.
4. **Settings buries its own menu.** Nine rows (safety, channel rules, updates) come before the first category (`settings/MainPage.kt`), so General, Player and the rest are below the fold, without icons. Opening Settings also leaves the activity, so the mini player disappears.
5. **Delete all is a floating button** stacked on Shuffle in Downloads (`downloads/DownloadsScreen.kt:180`). It asks first, but a destructive action shouldn't be the easiest thing to hit in a children's app.
6. **The audio player has no hierarchy.** Rewind, pause, forward, options and the autoplay switch are all solid red. Autoplay is a bare switch with no visible label. The unplayed part of the track is 1.03:1 against the background, so it is invisible. Previous and next have no spoken label (`audio/AudioControls.kt:66,77`).

### P2

7. **Three ways to sort.** Downloads and Playlist use a tonal button with a menu, Library uses red text that opens a sheet without showing the current choice, and the feed uses radio buttons. All of them just say "Oldest".
8. **Pink buttons on cream.** Floating buttons use `primaryContainer` (`#FADADF`), which appears nowhere else.
9. **Dark accent fails as text.** `#D6384E` on `#1A100F` is 4.03:1; section titles and links need 4.5:1.
10. **Edges don't line up.** Page margins are 8, 12, 16 or 24 dp depending on the screen; feed cards start 8 dp left of the header above them. `TubikSpacing` and `TubikRadii` exist but almost nothing uses them, and there are ten different corner radii.
11. **Hidden gestures.** Long-pressing a group chip plays the group (`feed/FeedHeader.kt:175`), and nothing says so.
12. **Channel list rows are overloaded.** Bell, music and a large Unsubscribe button squeeze "Science Kids" onto two lines.
13. **Empty states don't help.** The feed, playlists, downloads and channel list all say "Nothing here."
14. **Small touch targets.** Avatars are 36 dp, the lock button 44 dp, group chips about 32 dp, and the video autoplay switch is shrunk to 70%. Avatars also have no spoken name.
15. **Screens cut hard** from one to the next (`app/BrowseHost.kt:151`). The manifest opts in to predictive Back, but nothing follows the finger.
16. **Video page.** Up to six raised pills scroll sideways, Comments is one more raised pill, and related videos sit in a sideways carousel above an empty half screen.
17. **Untranslated text** in shared code: "Refresh", "Expand sidebar", "Collapse sidebar".

### P3

18. **Copy.** "Turn Tubik into a music player" describes audio-only mode in an app that removes music. Also "No-fullscreen resolution", "Checking every …", "Local Return Youtube Dislike extractor", "streams" for videos, and pages whose only section repeats the page title.
19. **Icons that mean something else.** Restart for refresh, copy for screenshot, open for picture-in-picture.
20. **Small inconsistencies.** The avatar is left of the text on cards and right of it on rows; both "·" and "•" separate details.

### Keep

The cream and red identity, lazy lists with stable keys, rows that toggle as one control, undo after swipes, layouts that rearrange at double font size, and safety state that only ever shows what `AccessControl` applied.

## Design

### Navigation

| | Phone | Tablet and Desktop |
|---|---|---|
| Tabs | Subscriptions, Library, Settings | Subscriptions, Library, Downloads; Settings at the bottom |
| Search | Icon in the header of Subscriptions and Library | The search field that is already there |
| Downloads | First item in Library | Its own sidebar item |
| About | Last item in Settings | Same |

- The app starts on Subscriptions.
- The three-dot menu goes away: it only held Settings and About. **Screen Pin** stays in the header.
- The header shows the tab's name on a tab, and a back arrow with the screen's name on anything opened from it.
- Search opens inside the current tab, so Back returns to where the user was.
- The tab editor and `TabSettings` go away. Stored values stay untouched, so older backups still import.
- `SEARCH` leaves `TubikTab` and `SETTINGS` joins it. Nothing reads the stored positions any more. `NoInternetActivity` keeps using `DOWNLOADS` as its only screen. Saved state that names the Search tab falls back to the start tab.

### Settings as a tab

- `BrowseRuntime` gets a `settings` page factory beside `downloads`. Each settings page becomes a `Destination`, so Back, saved state and the header need no special handling.
- `SettingsActivity` and `AboutActivity` go away. The update notification opens the Settings tab. File pickers must be registered while `MainActivity` is created.
- **Lock Settings must stay as strong as it is now.** One guard wraps every settings page, including one restored from saved state. Leaving the tab locks it again; rotating the device does not. While locked, nothing but the PIN prompt is composed; cancelling returns to the previous tab.
- The first page becomes a short menu with icons: **Safety** (Allowlist, Music Removal, Screen Pin, Lock Settings, Parent PIN, Channel rules), then General, Appearance, Player, Audio and video, History, Notifications, Backup, Updates, About. Safety stays first and shows its state in its summary.

### Screens

- **Subscriptions:** Videos and Episodes become tabs under the header. One chip row holds the groups; the filter icon moves to the header. The channel list becomes a labelled header action. The group's Play action moves to a visible button. Update progress is a thin line without text.
- **Library:** Downloads, Watch history, then Playlists and Series as sections. "New playlist" sits in the Playlists heading instead of a floating button.
- **Downloads:** Shuffle becomes a button in the list header; Delete all moves to the header's menu.
- **Channel list:** name and notification state per row; the rest moves to the row's options, and Unsubscribe is no longer one tap away.
- **Audio player:** only Play/Pause is filled. Previous and next join the transport row, autoplay moves next to the queue with a label, and the track is visible.
- **Video page:** flat tonal actions, a comments row, and related videos as a normal vertical list.

### Shared building blocks

One each, used everywhere: page margin (16 dp), sort control that names what it sorts and shows the choice, empty state with a next step, error state with Retry, section heading, and list row. Corner radii come from `TubikShapes` only.

## Steps

1. **Colours and building blocks.** Map every role in `AppTheme`; add a test that fails when a role used by shared UI is missing, for each accent in light and dark. Lighten the dark accent when it is used as text. Add the building blocks above.
2. **Tabs, header, search.** `TubikTab`, `Destination`, `Navigator`, `TopBar`, `TubikScaffold`, `MainActivity`, `DesktopBrowse`. Update `BaselineProfileGenerator`, which waits for the text "Search".
3. **Settings tab.** Port the `SettingsActivityTest` cases to the new page before deleting the activity, and add: restoring onto a settings page stays locked, leaving the tab locks again, the update notification respects the lock.
4. **Subscriptions.**
5. **Library, Downloads, Watch history, Playlist.**
6. **Players and video page.**
7. **Copy, accessibility, motion.** Fix strings and labels, 48 dp targets, a short fade between screens that respects the system's reduced motion setting, and predictive Back.

Steps 4 to 6 don't depend on each other.

### How steps 2 and 3 fit together

The Settings tab needs a page to show, so both land in one commit.

- `Destination.Settings(page: SettingsDestination)` is an ordinary screen. About is one of its pages. `SettingsScreen` loses its own top bar and `onBack`: the shell's header and `Navigator` do both.
- `SettingsPage` (a `BrowsePage`) is shared by both apps. The platform supplies its `SettingsControllers` and `SettingsHost` through `BrowseRuntime`.
- One `SettingsLock` per window holds whether Settings is unlocked. It locks when another tab is selected or a screen outside Settings is opened. It is saved with the rest of `SavedBrowse`, so rotation keeps it, and restoring a locked state never unlocks it.
- The page composes nothing but the PIN prompt while locked, whichever settings page was opened and however it was reached. Cancelling selects the tab that was shown before.
- `NoInternetActivity` has no tabs, and today reaches Settings through the menu that goes away. It keeps a Settings button in its header, behind the same lock.
- Desktop's Ctrl+comma selects the Settings item in the sidebar.

## Decisions (agreed with the user, 2026-12-31)

1. Setting a **Parent PIN** for the first time also turns on Lock Settings, because Settings is now one tap away for a child. It can be turned off again. PINs that were set before this change keep their current lock setting.
2. The tab editor is removed.

## Verification

- Goldens for every changed screen in light, dark, double font size and tablet. Add previews that use the header with real screens; today the shell preview only shows the word "Content".
- Hand test on a phone: colours of the bars, PIN lock, rotation inside Settings, update notification, Back from search, mini player above Settings.
- Hand test Desktop on Windows and Linux.
