# Design and interaction

**First launch.** Use the [system splash screen](https://developer.android.com/develop/ui/views/launch/splash-screen) with the adaptive icon foreground on a light or dark surface. Do not add a timed activity or wait for the network. The [welcome screen](../app/src/main/java/app/linesikeep/android/DiaryWelcome.kt) presents a local diary first and the optional Journiv connection second. Both cards work as single accessible actions. Keep the whole screen scrollable at large font sizes and in landscape.

**Identity.** The app name stays Lines I Keep in every language. Use the same three lines, folded page and bookmark in the [launcher](../app/src/main/res/mipmap-anydpi/ic_launcher.xml) and [repository mark](lines-i-keep.svg). Themed icons, widgets and notifications use the [single-color shape](../app/src/main/res/drawable/ic_lines.xml).

**Give writing and reading priority.** Lines I Keep uses Newsreader for journal text and Inter for controls. Use the existing Material 3 color roles and typography for new screens. Test the reader's font and size preferences, dark mode and dynamic colors. [JournalDesign.kt](../app/src/main/java/app/linesikeep/android/JournalDesign.kt) · [ReadingPreferences.kt](../app/src/main/java/app/linesikeep/android/ReadingPreferences.kt)

**Color palette and brightness are independent settings.** Ink blue pairs a cool paper surface with blue controls and copper highlights. Preserve the stored key `original` on upgrade. The writing button, editor cursor and links use the primary role, `#254FA9` on light paper and `#AFC7FF` in dark mode. The wallpaper palette uses Android dynamic colors on API 31 and later. Older devices use the app default. [JournalPalette.kt](../app/src/main/java/app/linesikeep/android/JournalPalette.kt) · [Contrast tests](../app/src/androidTest/java/app/linesikeep/android/PaletteContrastTest.kt)

**Keep actions close to the content they affect.** In the reader, the pencil opens the current entry for editing. In the calendar, it opens the editor for the selected day. In the editor, formatting and insert controls stay within reach when the keyboard is open. Details gives access to additional information such as location and tags. Preserve the selection and cursor position when the writer uses a tool. [Main navigation](../app/src/main/java/app/linesikeep/android/MainActivity.kt) · [Editor tools](../app/src/main/java/app/linesikeep/android/EditorTools.kt) · [Editor details](../app/src/main/java/app/linesikeep/android/EditorContextTray.kt)

**Adapt to the window.** The app switches to side navigation when the window is wide and tall enough. Test both a narrow phone window and a wide window. On input screens, check that the text field, primary action and back navigation remain accessible with the keyboard open, with large system fonts and in both languages. Give interactive icons meaningful accessibility labels. Expose active filters and formatting choices through selection semantics. [Navigation and insets](../app/src/main/java/app/linesikeep/android/MainActivity.kt) · [English resources](../app/src/main/res/values/) · [German resources](../app/src/main/res/values-de/)

The upstream design guide describes the character of the journaling interface and the relative prominence of content and actions. On Android, follow the window, focus and input behavior of native components. [Journiv design guide](https://github.com/journiv/journiv-app/blob/c5ea6b171db2b9cc5f97c353766adea5801f43d2/frontend/DESIGN.md)

The home screen widget opens today's editor after the journal unlocks. If the editor is already open, the widget returns to that session so its text and attachments remain available. The compact layout shows the Lines I Keep page with a bookmark. The wide layout adds the action label. The widget follows system colors from API 31 and has separate light and dark colors on earlier releases, independently of the in-app palette.

## Mobile usability review, December 2026

| User task | Where the control belongs |
| --- | --- |
| Correct a date after writing | The date in the reader, writer and quick log opens the calendar. Today and Yesterday apply immediately to the editing session. Saving still uses the normal revision check and draft flow. |
| Capture something from the timeline | Keep the pencil for writing. Put Quick log next to the pinned filter below the journal shortcuts. The calendar pencil uses the selected day. |
| Read or revisit an entry | Keep Edit and Pin visible. Group publication, PDF and deletion under More actions. Retry missing media beside the affected content. The reader for a check-in gives the pencil the same editing role as the reader for a written entry. |
| Find an entry or a collection | Search starts with text and results. The filter button shows how many groups are active and clearing them preserves the query. In the library, group destinations by task. Back from related entries leads to the collection that opened them. |
| Resume interrupted work | Put a draft with a revision conflict or a transfer that needs review ahead of ordinary drafts on the timeline. Explain what deletion does for the selected draft’s delivery state. |
| Manage an account | Put Profile on the account card and open Import or Export directly from its settings row. Keep notification and device-lock setup links with the setting that requires them. |
| View or attach media | Use one selection sheet for device and Immich. Keep playback and paging in the full-screen viewer. Accessible previous and next actions accompany the swipe gesture. |
| Read trends and maintain a collection | Keep chart values available as text. Put maintenance controls next to the library objects or transfer jobs they affect. |

## Material 3 Expressive

Use [Material design tokens](https://m3.material.io/foundations/design-tokens/overview) through the Compose theme. [JournalDesign.kt](../app/src/main/java/app/linesikeep/android/JournalDesign.kt) owns the color schemes, variable font families, shape scale and expressive motion scheme. [JournalComponents.kt](../app/src/main/java/app/linesikeep/android/JournalComponents.kt) defines shared layout roles for page insets, line length, row spacing, touch targets and the area reserved for the writing action. Use these roles before introducing a local measurement. Keep the primary action legible in the app, Ink blue and wallpaper palettes. Pair color with a shape, icon, text or accessible state.

### Contextual headers

The [navigation bar](https://m3.material.io/components/navigation-bar/guidelines) or rail identifies the active destination. Keep the labels and expose the current pane to accessibility services. Use the top of each page for its most useful information or control. Follow the [Material app bar guidance](https://m3.material.io/components/app-bars/guidelines) when deciding whether a title contributes anything.

| Screen | First control or heading |
| --- | --- |
| Entries | Place the journal shortcuts beside the visibility control. The timeline alone uses [enter-always scrolling](https://developer.android.com/develop/ui/compose/components/app-bars). Scrolling back reveals the shortcuts and library. Changing journals returns to the start of the list. |
| Calendar | The illustrated month heading and the handle above the entries both toggle week focus. Keep Today and More at the top. Horizontal swipes in the grid change the week or month. The entries pane pages by day. Pulling down from the top expands the week. The month strip below the grid replaces the paging arrows and the month dialog. |
| Search | The search field, microphone and filter toggle lead the page. Date range, People and Tags open directly. |
| Settings | Keep one compact heading above the account card. |
| Media | Show the month of the first visible group with the selected journal. Keep the filter, refresh and repair actions available while scrolling. |
| Reader, editor and quick log | The date opens the picker. Keep the actual entry title in the content only when present. Preserve the save status and a direct action for Details in the editor. Compact icon actions have labels and tooltips. |
| Other detail screens | Use one short heading beside Back. Keep useful instructions close to the fields they explain. |

### Component decisions

The [Material component catalog](https://m3.material.io/components) has 36 entries. Apply the following choices to the corresponding workflow.

| Components | Use in this app |
| --- | --- |
| [FAB](https://m3.material.io/components/floating-action-button/guidelines), extended FAB, FAB menu | Keep writing one tap away. Use a filled pencil, a descriptive action label and a tooltip. Use the medium size when there is room on a phone, the regular size while scrolling forward, in the reader or in short windows and the large size on an expanded rail. An extended label or a menu would add obstruction or another step here. |
| Buttons, icon buttons, split buttons | Save and confirm use text. Pin, refresh and close have accessible labels. Save to server, local draft and delete have different consequences, so avoid putting them behind one split button. |
| [Button groups](https://m3.material.io/components/button-groups/guidelines), segmented buttons | Use connected toggle buttons for two mutually exclusive options, including media source, import mode and matching any or all people. A first choice in the editor opens a picker and uses ordinary action buttons. |
| Date pickers, time pickers | Place the current date and time at the point of editing. Respect the account clock and Android system settings. |
| Loading indicator, progress indicators | Use a loading indicator for a blocking wait, a linear indicator near the work for inline operations and measured progress for active transfer jobs. |
| Navigation bar, navigation rail, navigation drawer | Four stable destinations fit the bottom bar or rail. Keep them directly accessible. Reserve a stable rail slot for the pencil when height permits. |
| Bottom sheets, side sheets | Use a bottom sheet for inserting and choosing media. The editor keeps its inline details on narrow screens. Use a supporting pane for editor metadata when there is enough room. |
| App bars, badges, cards | Use one compact page bar, show a count of active filter groups and keep related entry content together in one card. |
| Carousel, lists, dividers | Keep chronology stable with lists. Media browsing uses a grid and a full-screen pager. Changing thumbnail sizes during a swipe would make selection harder. Use space for groups and dividers for distinct tools. |
| Checkboxes, chips, radio buttons, switches | Use checkboxes for multiple choices, chips for timeline and search filters, radio semantics for single choice and switches for immediate settings. |
| Dialogs, menus, snackbars | Confirm destructive changes in a dialog. Keep secondary actions in a scoped menu. Use a snackbar for transient feedback and keep recoverable failures visible near the action. |
| Search, text fields, tabs | Give the search field a clear action and voice input. Keep results visible with filters collapsed. Use scrollable tabs for profile and transfers. |
| Sliders, [toolbars](https://m3.material.io/components/toolbars/guidelines), tooltips | Reserve sliders for continuous values such as playback. Preserve the compact, swipeable format strip while typing. Provide a plain tooltip for each format, pin and pencil. Keep Undo and Redo in fixed positions. |

### Regression checks

- Test keyboard focus during selection, link cancellation, attachment insertion, media undo and redo. Reopen the editor to verify that the most frequently used formats lead the row. Check with enlarged text and a narrow window.
- Verify that each long record name has distinct Edit, related entries and overflow actions in the accessibility tree. Test focus order with TalkBack.
- Test city and offset searches, profile changes and transfer timestamps across a daylight-saving boundary. Switch between phone and rail layouts and check access to the last row.


## Adaptive reading and editing

Keep the same reader and writer across window changes. At 840 dp wide by 480 dp high or larger, check the available width after font scaling before enabling two panes. The timeline and selected reader scroll independently. The navigation rail pencil starts an entry in the selected journal. The pencil beside the open entry edits it. The editor keeps its text canvas when opening Details on a wide screen. Test the narrow fallback with a 200% font and the IME open.

Preserve labels in the navigation bar. Pair the moving indicator with a filled or heavier icon. Selecting a destination again returns to the start of that page without clearing search criteria. Use system haptic feedback after a successful pin change. Compose animations follow the system animator duration scale. Gallery transitions use only the bounds and bitmap of a currently composed thumbnail. When no matching thumbnail is visible, fade the viewer instead.
