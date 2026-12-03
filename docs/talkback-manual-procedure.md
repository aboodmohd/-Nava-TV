# Manual TalkBack verification (owner only)

Automated instrumentation verifies the virtual accessibility tree, focus and actions through `UiAutomation`. It does **not** verify screen-reader speech, real TalkBack gestures, or the OEM TalkBack build on the StarSat. The following procedure must be performed by the project owner and its result recorded verbatim before any human TalkBack claim is made.

## Setup

1. Use the development launcher only: `tv.nava.home.dev` (release-dev build). Do not change the production `tv.nava.home` install, its preferences, or the default Home assignment.
2. On the StarSat, open Settings → Accessibility and enable TalkBack. If the TV's firmware labels it differently, record the exact label. Note the original accessibility values first so they can be restored.
3. Leave the 1920x1080 rendering override unchanged.

## Procedure

1. Launch `tv.nava.home.dev` and wait for the catalog to populate.
2. With TalkBack focus on Home, swipe right through the nodes and record the spoken labels. Expected: the four top tabs (Home, Store, Search, Settings), the current hero app's `Open …` action, its favorite action, and the visible app tiles.
3. Double-tap the focused `Open …` action and confirm the app launches, then return to the development launcher. Record whether speech announced the click.
4. Move remote D-pad focus to a different app and confirm TalkBack announces the newly focused node without moving accessibility focus away from the node the user last touched.
5. Open Store by remote input and confirm a `Back to Home` node is spoken and no covered Home action is reachable. Traverse the grid beyond the first row and confirm each tile announces its own label and bounds.
6. Open Search and confirm the `Search query` label updates after typing or deleting characters. Confirm result nodes announce `Open …`, `Search YouTube for …`, or `Search the web for …` as appropriate, and that stale result nodes are not spoken after Back.
7. Open Quick Settings and confirm each tile announces its value, the volume control announces a percentage in range 0–100, and `Close Quick Settings` is reachable. If the TV reports fixed volume, confirm the volume node is readable but cannot be adjusted.
8. Trigger a catalog change (install or remove an unrelated app) while Home is open and confirm no stale app node is spoken and no duplicate identity appears.
9. Rotate the TV or cause activity recreation, then confirm selection is restored and TalkBack focus is not stranded.
10. Disable TalkBack and restore the original accessibility settings values. Confirm production Nava TV is still the default Home.

## Reporting

Record for each step: pass/fail, the exact spoken label where relevant, device firmware/build, TalkBack version, and any timing or gesture issue. Do not mark a step pass from instrumentation evidence alone.
