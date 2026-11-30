# Logcat action parity: static evidence

Target: installed Android Studio `D:/AndroidStudio/plugins/android/lib/android.jar`. This report is static evidence, not runtime verification. No IDE or device was started or controlled. Existing Fernflower output is under `../../decompiled/fernflower/com/android/tools/idea/logcat`; precisely selected external action families were extracted to `actions.jar`, `detail.jar`, `settings.jar` in this directory and decompiled with existing CFR 0.152 to `decompiled/com/android/tools/idea/ui`.

## Toolbar order and enablement

`LogcatMainPanel.java:createToolbarActions` lines 1270–1297:

1. Clear Logcat (`Actions.GC`): connected device AND nonempty backlog, per `actions/ClearLogcatAction.java:update`. Calls presenter.clearMessageView; native service clear and document/backlog clear are separate presenter work. File panels have no connected device, so this toolbar action is disabled even though presenter supports local clearing.
2. Pause/Resume (`Actions.Pause` / resume icon): connected device, `PauseLogcatAction.update`; toggles presenter.pauseLogcat/resumeLogcat, label/icon follow state. Pausing cancels acquisition rather than merely freezing display.
3. Restart Logcat / Reload File: connected selected device => restart; selected file => reload only when auto-load flag delay is not positive, and file exists. Otherwise disabled. `RestartOrReloadLogcatAction` + `Kt.presentForDevice/presentForFile/isAutoLoadFileEnabled`.
4. Scroll to End toggle (`RunConfigurations.Scroll_down`): selected if caret is on final line AND scroll is at bottom; toggle off moves caret to previous line (clamped). Clicking arbitrary lines stops auto-follow. `LogcatScrollToTheEndToolbarAction.isSelected/setSelected`.
5. Up the Stack Trace.
6. Down the Stack Trace.
7. Soft Wrap (`ActionUtil.copyFrom(EditorToggleUseSoftWraps)`): presenter.isSoftWrapEnabled/setSoftWrapEnabled.
8. If `LOGCAT_EXPORT_IMPORT_ENABLED`: separator, Import Logs from a File, Export Logs to a File.
9. Separator, Configure Logcat Formatting Options (`Actions.Properties`): Standard View, Compact View, separator, Modify Views.
10. Separator, Split popup (`Actions.SplitVertically`), with actions from splitting-tabs group.
11. If `LOGCAT_DEOBFUSCATE`: Load Proguard Mappings (`ObjectBrowser.AbbreviatePackageNames`).
12. Separator, Screen Capture (`StudioIcons.Emulator.Toolbar.SCREENSHOT`), Screen Record (`SCREEN_RECORD`).

Feature flag values were not observed by running the IDE; do not infer a button's visibility solely from the class existing. The user reference screenshot visibly shows the Import/Export block: y295 is Import (diagonal arrow into an L-shaped frame), y321 is Export (diagonal arrow out of that frame), followed by Formatting at y350. A follow-up exact icon audit corrected an earlier mistaken statement that the block was absent. `AllIcons$ToolbarDecorator` bytecode maps Import/Export to `expui/general/import.svg` / `expui/general/export.svg`; the `_dark.svg` resources in `D:/AndroidStudio/lib/intellij.platform.ide.jar` match the screenshot shapes. Collapse All/Expand All resources instead consist of vertically opposed V chevrons. Copies are retained under this work directory's `icons/`. MainPanel's constructor creates the action toolbar directly from createToolbarActions, sets its target and adds it to the left; there is no constructor-time injection of Collapse All/Expand All. Thus these specific diagonal icons are conclusively Import/Export, not folding controls.

## Stack occurrence navigation is not Find navigation

`LogcatOccurrenceNavigator.hasOccurrences/getStackFrameHyperlinks/goOccurrence` and `LogcatOccurrenceNavigatorKt.isStackTraceLink`:

- Only valid `RangeHighlighter` with `FileHyperlinkInfo`, not collapsed by folding, within one document line, whose full line matches `^\s*at .+\(.+\)$` qualifies.
- Deduplicate frames by document line.
- Down begins after current line's end; Up before current line's start. Wrap to first/last when no subsequent/preceding frame. Both buttons enable when at least one qualifying frame exists.
- `LogcatNavigatableAdapter.navigate` moves caret, scrolls MAKE_VISIBLE, navigates source hyperlink, restores old followed-link styling and applies followed-link attributes to current target. It returns occurrence index/count to IDE navigation infrastructure.
- `PreviousOccurrenceToolbarAction` and `NextOccurrenceToolbarAction` copy presentation from PreviousOccurence/NextOccurence but explicitly set `CustomShortcutSet.EMPTY`. Do not assign search-result shortcuts to them.
- This requires actual resolved source-file links/project indexing. A raw regex match without a source file is not equivalent.

## Editor right-click order

`LogcatMainPanel.getPopupActionGroup`, lines 846–890:

Copy; Copy Message(s) Text; Search Web; Fold Lines Like This; Add/Remove the field term to Filter; Ignore Tag; Ignore App; Create Scratch File from JSON/XML; separator; split actions; separator; Force stop application; Kill process; Crash application; separator; Clear Logcat; separator; extension group `Logcat.PopupActions`.

- **Copy** uses IDE CopyAction selection semantics and EditorCopy presentation.
- **Copy Message Text** uses document range markers overlapping selection; selection ending on `\n` excludes that final newline from overlap range. With no selection it finds caret message. Entire original message bodies are joined with `\n` and a final `\n`; timestamp/PID/tag/app/level are excluded. Label singular/plural depends count, hidden at zero. Evidence `ActionExtensionsKt.getLogcatMessage/getLogcatMessages/endsOnLineBreak`, `CopyMessageTextAction.update/actionPerformed`.
- **Search Web** is IDE `SearchWebAction`; exact external search-provider preference/URL is not owned by Logcat and not inspected here. Do not hardcode a supposed Logcat search engine as observed parity.
- **Fold Lines Like This** accepts nonblank single-line selection, or current full nonblank line when no selection. Multiline selection hides action. It opens ConsoleConfigurable editing foldings only, preadds selected text as rule, then calls foldImmediately on every open Logcat presenter. Evidence `LogcatFoldLinesLikeThisAction` + `Kt.getSingleLineSelection`. Rules are IDE-wide console rules, not a tab-only transient collapse.
- **Toggle field Filter** only appears for a `FilterHint` at caret and when `FilterUtilsKt.toggleFilterTerm` can produce a new valid query. Visible label Add/Remove the derived quoted/exact field term. Evidence `ToggleFilterAction.update/actionPerformed`, `ToggleFilterActionKt.getFilterHintTerm`, `EditorUtilsKt.getFilterHint`. It is field-position sensitive, not always current row's tag.
- **Ignore Tag/App** only appears when caret falls in a displayed Tag/AppName hint respectively. Adds exact full value to global AndroidLogcatSettings ignoredTags/ignoredApps and reloads every open panel. Evidence `IgnoreTagAction`/`IgnoreAppAction` plus helper `findTagAtCaret/findApplicationIdAtCaret`. It does not just append `-tag` to current query.
- **Scratch JSON/XML** searches current message body (not arbitrary selection) for first `{` to last `}` valid JSON object, otherwise first `<` to last `>` valid XML. JSON before XML, valid parsing required. Formats via IDE ScratchFileCreationHelper, creates a fresh `logcat.<extension>` scratch file and opens editor. Hidden when neither qualifies. Evidence `CreateScratchFileAction.Companion.findEmbeddedData`, `EmbeddedLanguage.findInText`, `CreateScratchFileActionKt.isJson`, XmlDetector. JSON array-only content is not directly recognized by this brace finder.

## Terminate application actions

Evidence `actions/TerminateAppActions.java:update/findProcess` and nested actions:

- Starts hidden and disabled. Needs project, current caret message header, connected selected device; visibility then follows SDK condition. Enablement additionally requires a running **JDWP-tracked** process on that connected serial with PID equal message PID OR processName equal message processName. Stale logs can match a restarted process by name.
- Force stop: any SDK, package cannot be `system_process` nor `pid-*`; uses AdbLib ActivityManager.forceStop(packageName).
- Kill process: any SDK, no extra package constraint; sends **JDWP VirtualMachine.Exit with exit code 1**, not ActivityManager kill, shell kill, or force-stop.
- Crash application: SDK >=26, same valid package constraint as force stop; uses ActivityManager.crash(packageName).
- Operations execute asynchronously in process scope. IOException logs warning and posts ERROR notification group `TerminateAppAction` titled Logcat, with action-specific message. No additional confirmation dialog is present in these classes.

## Proguard/R8 deobfuscation

- `SetProguardMappingAction.actionPerformed`: choose one normalized file with extension `txt`, `map`, `pgmap`. Initial selected path is first `LogcatR8MappingsToken` mapping from project if any; needs project/presenter. No update override adds a separate connected-device condition.
- `LogcatMainPanel.setProguardMapping` lines 1306–1320: first formatter.setProguardMapping; next reloadMessages; only after success set proguardPath. InvalidMappingFileException opens Error/close dialog with 'Failed to add mapping file' and exception text.
- `MessageFormatter.setProguardMapping` calls `ProguardMessageRewriter.loadProguardMap`: creates R8 Retrace command, validates by running empty stack trace, atomically stores retracer/path.
- `reloadMessages` lines 1152+: clears rendered document, asynchronously replays **all original backlog messages** through MessageProcessor; current filter/format remains effective. Does not restart collection or replace backlog with retraced bodies.
- Formatter triggers only exception-like bodies matching `\n\s*at .+\((?<filename>.+)\)\n` somewhere. With deobfuscation flag enabled, optional project automatic R8 mapping is tried first; when it changes output, explicit mapping is skipped. Otherwise explicitly loaded mapping rewrites via R8 Retrace. Changed output gains italic `Stack has been retraced with <mapping>` annotation, then exceptionMessageRewriter extension transformations run. Original message remains associated with rendered range. Regex-only class-name replacement is not accurate R8 retrace parity (line ranges, inlining, ambiguity matter).

## Screenshot

Precise new evidence `decompiled/com/android/tools/idea/ui/screenshot/ScreenshotAction.java`, `ShellCommandScreenshotProvider.java`, `ScreenshotViewer.java`:

- update enables iff ScreenshotParameters data exists; **no explicit SDK >=19 check**. LogcatMainPanel.uiDataSnapshot supplies it only for connected device.
- action requires project; uses primary display unless DisplayInfoKeys provides display ID. Modal acquisition progress; shell provider screenCapAsBufferedImage plus display metadata/rotation.
- Viewer shows capture preview. Top buttons: Recapture, Rotate Left/Right only if no DisplayInfoProvider and device is HANDHELD, Copy to Clipboard.
- Decoration choices: Rectangular always; Display-shape Clip if decorator supports clipping or round display; Play-compatible if Wear screenshot has equal width/height; available device frame skins follow.
- Resolution combo **100%, 50%, 25%**. Current output image, including transformation, is copied/saved.
- Save location display + Configure Save; settings use filename template/counter/time expansion and post-save NONE/SHOW_IN_FOLDER/OPEN. PNG output.
- Actual device skins and exact saved default preferences are environment dependent, unobserved. Cannot promise all frames without same SDK skin resources.

## Screen recording

Precise new evidence `decompiled/com/android/tools/idea/ui/screenrecording/{ScreenRecorderAction,ScreenRecorderActionKt,ScreenRecordingSupportedCacheImpl,ScreenRecorderOptionsDialog,DeviceScreenRecordingSettings,ShellCommandRecordingProvider,ScreenRecorder}.java`:

- update enables iff params and project, featureLevel>=19, supported-cache true and serial not currently recorded by action instance.
- Supported cache requires connected provisioned device. Virtual device returns true; API<19 false; Wear API<30 false; Google/Samsung physical manufacturers return true; others asynchronously probe `ls /system/bin/screenrecord` exact returned path; optimistic true while pending and retry on error. Actual installed-binary support is not reducible to SDK condition.
- Options order: maximum-length note, **bitrate 1–32 Mbps**, resolution **100/75/50/37/25 percent**, Show taps, Use emulator recording checkbox only if AVD directory provided, save directory + Configure Save link. OK label starts recording. Defaults: bitrate4,scale1.0,showTapsfalse,useEmulatorRecordingtrue.
- Maximum length **30 minutes** when selected emulator recording or API>=34; **3 minutes** older physical/device shell mode. No user arbitrary duration field in this dialog.
- On start remembers `settings get system show_touches`; applies selected Show taps through `settings put system show_touches`; restores old setting after completion and in exceptional cleanup.
- Size via DisplayInfoProvider or `wm size`; scaled dimensions round to multiple of16. 100% passes zero width/height, allowing native default.
- Physical/shell provider writes `/sdcard/screen-recording-<millis>.mp4`; emulator provider writes AVD `tmp.webm` when selected. ScreenRecorder uses progress/countdown dialog with Stop; pulls completed recording to configured target, increments counter, performs post-save action. Cancellation/disposal stops recording; provider cleans remote file on disposal.
- Shell recording uses AdbLib screenRecord with structured options and stop deferred; stopRecording completes signal (actual shell SIGINT mechanism belongs AdbLib and was not inspected). Do not claim `Process.destroy` identical without MP4 finalization validation.

## Shortcut limits and remaining unknowns

`META-INF/logcat.xml` registers Logcat.ToggleViewFormat, ClearLogcat, PauseResumeLogcat, RestartLogcat, ToggleSoftWrap, but contains no keyboard-shortcut assignment. `LogcatKeymapExtension` provides customizable category. Editor/search/copy/completion use IDE keymap and can differ by profile/user settings. Previous/Next toolbar actions explicitly clear shortcuts. Exact current user's custom keymap is not inferred from defaults.

Search bar actions belong IDE EditorSearchSession rather than Logcat toolbar; reference image's arrows next to result count are search-result navigation, distinct from left-side stack arrows. Third-party popup actions can extend visible menu beyond shipped core.

Runtime feature flags, enabled-state timing, actual dialogs/font scaling, source links from project indexing, OEM screenshot/record support, and IDE search-provider/user keymap settings remain unverified. No assertion of complete 1:1 is justified by this static report alone.
