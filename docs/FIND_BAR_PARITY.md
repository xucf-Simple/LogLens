# Editor Find bar: precise static audit

The user reference has two separate arrow-shaped controls. No meaning below was inferred solely from its icon. Primary evidence was extracted from installed `D:/AndroidStudio/lib/intellij.platform.lang.impl.jar`, `intellij.platform.ide.impl.jar` and `intellij.platform.vcs.impl.jar` into `find-classes.jar`, `find-details.jar`, `find-state.jar`, and decompiled locally under `decompiled/com/intellij`. No IDE runtime or device was accessed.

## Left-to-right mapping

| Reference control | Concrete implementation | Behavior |
|---|---|---|
| Leftmost `›`, around x58 | `SearchReplaceComponent.ModeAction` | Toggles Find / Replace mode, `EditorSearchSession.toggleSearchReplaceMode` sets replaceState inverse. Uses ChevronRight/Down, tooltip Switch to Replace/Find. It has no read-only-editor exclusion in this action. It is not history, expand query, or multiline search. |
| Search magnifier/history, around x92 | `SearchTextArea.ShowHistoryAction` | Opens FindSettings recent find strings; on selection sets search JTextArea text. Uses SearchWithHistory. `ShowSearchHistory` active-keymap binding. Distinct from Logcat filter history/favorites. |
| Inner `×`, around x529 | `SearchTextArea.ClearAction` | Sets search field text empty, sets JUST_CLEARED marker so selection restoration differs from deleting all text. Does not clear logs. |
| Bent/return arrow, around x549 | `SearchTextArea.NewLineAction` | Inserts literal newline at field caret using `DefaultEditorKit.InsertBreakAction`. Supports multiline search. Icon SearchNewLine, shortcut Windows Ctrl+Shift+Enter, macOS Command+Shift+Enter. It is not wrap-around or history. |
| `Cc`, around x581 | `ToggleMatchCase` | FindModel.caseSensitive toggle; persists local case preference in FindSettings. Independent of top Logcat query's Match Case. |
| `W`, around x607 | `ToggleWholeWordsOnlyAction` | FindModel.wholeWordsOnly; persists local whole-word preference. It is not Soft Wrap. |
| `.*`, around x633 | `ToggleRegex` | FindModel.regularExpressions, persists local regex preference. Does not turn whole-words/case off in this action. Java regex validation. |
| `0 results`, around x680 | `StatusTextAction` + `EditorSearchSession.searchResultsUpdated` | Counts rendered document matches, current cursor index if any; separate No selection, Too many matches, Incorrect regular expression states. Exceeding limit displays Click to highlight, which increases limit to Integer.MAX_VALUE. |
| Up/Down after results | `PrevOccurrenceAction` / `NextOccurrenceAction` | Search text matches, not source stack frames. Enabled when session exists, no search running, and matches exist. Uses FindPrevious/FindNext keymap plus EditorUp/Down and Shift+Enter/Enter for single-line search. |
| Funnel | `ShowFilterPopupGroup` via `EditorSearchSession.createFilterGroup` | Search scope + textual search context, detailed below. |
| Vertical dots | `EditorSearchSession.createMoreGroup` | Find All / Show in Find Window; Multiple Cursors section: Add occurrence, Remove occurrence, Select All Occurrences; separator; Scroll to Results During Typing. |
| Rightmost `×`, around x1805 | `SearchReplaceComponent.CloseAction` | Closes editor search header, disposes live-preview highlights, returns focus to log editor. Active `EditorEscape` keymap registered on component. Does not clear logs or close Logcat tab. |

The actual builder order is `StatusTextAction, PrevOccurrenceAction, NextOccurrenceAction, filter group, more group`; embedded field actions are `ToggleMatchCase, ToggleWholeWordsOnlyAction, ToggleRegex`. `EditorSearchSession` constructor lines ~248 and methods ~336–369 provide this source order.

## Funnel and its effect on Logcat

`createFilterGroup` prepends **In Selection** (`ToggleFindInSelectionAction`), extension group **Editor.Search.Filter.Results**, and Search Scope separator to normal `ShowFilterPopupGroup` actions:

- Anywhere;
- In Comments;
- In String Literals;
- Except Comments;
- Except String Literals;
- Except Comments and String Literals.

These set FindModel.SearchContext, not Logcat query grammar. The funnel gains a badge when context !=ANY or a child filter toggle is selected. Their effective comment/literal matching depends on IDE document language/PSI token handling; Logcat creates an ordinary console document, so cannot honestly claim Java comment/literal semantics for its arbitrary body text without additional FindManager runtime evidence.

**In Selection is usable in Logcat**: update only requires SearchSession and setSelected writes FindModel.global=!state. LivePreview `FindUtil.EditorSelectionSearchAreaProvider` responds when !global and uses editor selection area. With selection-only enabled and no selection, status is No selection. It does not extract selection text into the top Logcat filter.

**Filter.Results is not a Logcat log-filter toggle**: PlatformActions.xml declares an empty public group. Scanning installed lib XML found VcsActions.xml adds only `ToggleSearchInChangesAction`; its update requires DiffDataKeys.DIFF_CONTEXT, non-replace search, and supported diff search provider. No DiffContext is supplied by LogcatMainPanel, so this VCS action is hidden in ordinary Logcat. Other plugins could add actions; user plugin state is not observed. Do not fill the empty group with invented `show matched logs only` behavior.

## More-menu enablement, including read-only console

**Multiple selections remain usable on a viewer**:

- `OccurrenceAction.update`: valid EditorSearchSession; visible in Find mode; enabled with matches and (availableForSelection or findModel.global). No viewer/writeability gate.
- Add calls `EditorSearchSession.addNextOccurrence` -> SearchResults.nextOccurrence(true), retaining old selections.
- Remove calls removeOccurrence -> SearchResults.prevOccurrence(true), removes current selection.
- Select All calls `FindUtil.selectSearchResultsInEditor`, then closes search header. Select All is also available for selection-only and Replace modes. It sets all carets/selections, respects max-caret count, and reports max-carets overflow.
- `CaretModelImpl.supportsMultipleCarets` literally returns true. Logcat `util/EditorUtilsKt.createLogcatEditor` creates `EditorKind.CONSOLE` viewer but does not disable multiple carets.
- Read-only means these selections may be copied, but editing through user typing is prevented. The ModeAction nevertheless opens replace UI; actual replacement writes are not yet runtime verified and should not be described as modifying original acquisition backlog.

**Find All / Show in Find Window** (`FindAllAction`) additionally requires project, matches, and PsiDocumentManager.getPsiFile(editor.document)!=null. Logcat's `createDocument(true)` followed by createViewer does not bind a file/PSI. Static evidence therefore indicates disabled Find All on ordinary Logcat; do not implement a new functional results window and call that observed parity.

**Scroll to Results During Typing** toggles FindSettings global preference only (`ToggleScrollToResultsDuringTypingAction`). LivePreview handles subsequent movement. It is separate from log auto-follow/Scroll to End.

## Search state details

- `updateResults` Java `Pattern.compile`; invalid regex sets error background, clears matches, status Incorrect regular expression. A pattern solely containing one or more `|` gets empty-string-matches status.
- Empty query clears highlights/results. Ordinary clearing may restore initial selection/caret; ClearAction's JUST_CLEARED marker suppresses that restoration.
- SearchResults reaches boundary by setting notFoundState first; the following Next/Previous call consumes that state and searches from beginning/end. Source shows two-step boundary/wrap behavior, not a user-selectable Wrap Around toggle.
- Search only sees currently rendered/formatted/filtered document. It does not search hidden backlog or packages outside current panel.
- Font zoom/multiline field row count/active shortcuts and actual visual state depend IDE settings. No current user's custom keymap has been read.

## Evidence and limits

Concrete implementation files: `decompiled/com/intellij/find/{EditorSearchSession,SearchReplaceComponent,SearchTextArea,FindAllAction,FindUtil}.java`; `decompiled/com/intellij/find/editorHeaderActions/{ToggleMatchCase,ToggleWholeWordsOnlyAction,ToggleRegex,ShowFilterPopupGroup,ToggleFindInSelectionAction,OccurrenceAction,AddOccurrenceAction,RemoveOccurrenceAction,SelectAllAction,PrevNextOccurrenceAction,NextOccurrenceAction,PrevOccurrenceAction,ToggleScrollToResultsDuringTypingAction}.java`; `decompiled/com/intellij/find/impl/livePreview/SearchResults.java`; `decompiled/com/intellij/openapi/editor/impl/CaretModelImpl.java`; `decompiled/com/intellij/openapi/diff/impl/ToggleSearchInChangesAction.java`.

Source uses CFR pseudo-Java for some coroutine or compiler constructs; statements above are directly readable methods, not assumptions about undeciphered bodies. Runtime behavior for generic SearchContext on plain console, actual Replace operation, and third-party filter extensions remains unverified.
