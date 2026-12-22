# On a unit: what only a person can check

**English** · [Português (Brasil)](DEVICE-CHECKLIST.pt-BR.md)

The repository's tests run with no unit, and `tools/unit-check.sh` checks the protocol on a real HX Stomp from the
computer. What is left is what is only seen with the tablet (or phone) in hand and the unit plugged into an amplifier: the
touch, the screen, the sound, the LED, the pedal. This list is that remainder, in the order that takes the least time,
the riskiest first. Each item is one line: what to do → what must be seen. What each item covers is in
[COVERAGE.md](COVERAGE.md).

Marks: **[WRITES]** writes the unit's storage (presets, IRs or Global Settings); the others only touch the preset being
edited and are discarded. **[first time]** has never run on a unit.

## Before starting (5 min)

- A backup made now by the app itself (preset list → ⋮ → Backup), kept **off** the tablet, and a second one, from another
  day, kept somewhere else. Every [WRITES] item counts on them.
- An **empty** preset for the tests (called V here) and a second empty one (W) for the items that save. Not a position
  that `desk audit` lists with "no document on the unit": a backup has nothing of it, and Restore all leaves it as it is.
- Note down: the unit's firmware (About), the preset it was on, the BPM (Settings → MIDI/Tempo), the VOLUME level.
- A guitar plugged in, sound coming out. An expression pedal on EXP 1, if there is one.

## 1. What writes the storage (25 min)

Do these first, with a fresh head. After each item, look at the unit's own screen.

1. **[WRITES]** In V: add a block, tap the Save icon → the icon goes dark; go to another preset and back → the block is there.
2. **[WRITES]** In V: ⋮ → Save as…, position W, another name → a warning that W will be replaced; then W has the block and the name, V is as it was.
3. **[WRITES]** In V with an edit: the › arrow → the question Save / Discard / Cancel; try all three (Cancel stays; Discard loses; Save keeps).
4. **[WRITES]** List: hold a preset of yours that has its own tempo → Copy; hold W → Paste → W equals the original, **its BPM included** (compare on the unit's screen).
5. **[WRITES]** List: hold W → Rename → the new name in the list and on the unit, without W being loaded.
6. **[WRITES]** **[first time]** Restore all: open the backup just made (Open preset file… → the zip) → Restore all… → confirm → the message counts W and V as "written" and the rest as "already the same"; V and W are empty again; your main preset is the same; BPM and VOLUME as noted.
7. **[WRITES]** **[first time]** Restore all again, with nothing changed → "0 written", and nothing flickers on the unit.
8. **[WRITES]** Settings → Preferences: change an option and change it back → the unit's screen follows both times.
9. **[WRITES]** Settings → Global EQ: switch it on with a strong treble cut → the sound changes; off → it comes back. ("On" must be the EQ acting.)
10. **[WRITES]** Footswitch → On hold (FS2): pick "a function of the unit: Tuner" → the app says it holds for every preset and asks; hold FS2 → the tuner. Put it back.
11. **[WRITES]** **[first time]** Footswitch → On hold (FS2): "turn this block on and off" → the app picks a hidden footswitch by itself; hold FS2 → the block goes on and off. Undo it; check that Settings → Footswitches is as noted.
12. **[WRITES]** An IR block in V: the IR list → import a `.wav` from the tablet → it shows in the first free slot and the block points at it; hold → rename; hold → remove.
13. **[WRITES]** A NAM block in V: import a `.nam` from the tablet → the same; the measured load goes up; remove it.
14. **[WRITES]** Settings → More Blocks: on → a preset of 8 blocks shows "+"; add the ninth → taken, the DSP goes up. Off again if that was the state noted.

At the end: `tools/unit-check.sh` from the computer (or the comparison with the backup) confirms nothing but V and W changed.

## 2. The preset being edited: blocks and knobs (20 min)

All in V, without saving. Undo at the end.

15. Add a block (Distortion), change its model, drag it to another position and to the lower row, remove it → the app's chain and the unit's screen the same at each step.
16. **[first time]** A rotary knob: drag up and down (the whole range in about 200 dp), slowly (fine), starting sideways (follows the arc) → the sound follows with no lag; a single tap changes nothing.
17. **[first time]** Two taps (or a hold) on a knob → the typed value's window with "Default: x"; type → the exact value on the unit.
18. The lock closed → dragging changes no value; scroll a model of many knobs without turning one.
19. **[first time]** Block ⋯ → Copy; hold a free position → Paste → the same model, values and on/off.
20. **[first time]** Paste over a block of another model → a confirmation; then the new block, without the old one's assignments.
21. **[first time]** Copy a block that has a footswitch and a knob on the pedal, from a preset of yours; paste it in V → the FS, its colour and name and the controller with its two ends come along; a step and the pedal confirm.
22. **[first time]** Paste the same block where its FS is already in use → the block comes in and a notice says what did not come and why.
23. **[first time]** The star on a model of the list → the "★ Favourites" shelf at the top; close and open the app → still there.
24. **[first time]** ⋯ → "Save as my default" on a model; add the same model elsewhere → it starts with those values; ⋯ → clear → it starts as the factory has it.
25. Amp: "+ Cab" → the pair; switch between the halves; change the cab; "Cab…" → take it away.
26. Two rows: S opens the split, change it to Crossover and A/B; the arrows move the split and the mix → the unit's screen draws the same; the sound on each side agrees.
27. The IN panel: "From:" Return L/R and USB 5/6 → the sound goes and comes as the source says; gate, threshold and decay change the sound. The OUT panel: level and pan.
28. Top bar: drag VOLUME → the level changes; hold → what the physical knob controls, "Nothing" included.
29. Playing: the IN and OUT bars move; "measured" beside the DSP changes when a heavy block is switched on.
30. **[first time]** Open from a file a preset with a tempo-synced delay or modulation (the kind firmware v4 drops) → either it loads whole or the message "The unit did not keep the preset…" shows; never a silently empty preset.

## 3. Footswitches, controllers, snapshots (15 min)

31. Block → FS1 → FS1's LED lights in the category's colour; a step turns the block on and off. Momentary → only while pressed.
32. The FS's pencil: its own name and colour → the unit's screen and LED show them.
33. Knob → "What controls it" → EXP 1 with a minimum and a maximum → the pedal sweeps only that range.
34. Knob → FS2 → a step goes between the two ends. Knob → Snapshots → each snapshot keeps its own value.
35. Knob → MIDI CC (if there is something to send a CC) → the value obeys the CC.
36. Snapshot 2 → rename, colour → screen and LED; Copy on 1, Paste on 3 → the same as 1.
37. **[first time]** In a snapshot, switch a block off; go to another snapshot and back → the block is off only in that one.

## 4. Command Center (10 min)

38. **[first time]** The new screen: the drawing of the unit, each source touchable; on a phone, the list.
39. On preset load → MIDI CC (Instant 1) → lit on the drawing; it leaves by MIDI OUT when the preset loads again (if there is something to see it with).
40. FS3 → Snapshot → a step on FS3 changes snapshot (the unit makes the footswitch's node itself).
41. **[first time]** FS3 → On hold → "send a command" → a hold fires it; taken away → it no longer fires.
42. **[first time]** After changing only a command, the Save icon is lit.

## 5. Files and backup (15 min)

43. List → export a preset of yours as `.hxp`; in V, Open file → the whole chain; nothing saved.
44. **[first time]** Open in V an `.hlx` exported by HX Edit itself → chain, values, footswitches, snapshots; the notice lists what did not come; **listen**, and check the BPM.
45. **[first time]** Open HX Edit's `.hxb` backup → the list of presets → one of them comes into V.
46. **[first time]** Export an `.hlx` from here and open it **in HX Edit** → it opens with no error and sounds the same. (The last time HX Edit is needed.)
47. Backup → pick Google Drive → the progress to its end, "ok"; the zip opens again and lists the presets by name.
48. From the opened backup, tap a preset → it comes into V, not saved.

## 6. Over the network (15 min, needs the computer)

49. **[first time]** On the computer with the unit on USB: `desk bridge`. On the tablet, no cable: Connect over the network → the bridge shows by itself → type the code → connected.
50. **[first time]** Turn a knob and change preset → it feels live, as on the cable.
51. **[first time]** Leave it alone for 5 minutes → still connected.
52. **[first time]** Switch the tablet's Wi-Fi off for 10 s and on → a clear message; "Try again" reconnects.
53. **[first time]** About → Disconnect → the bridge prints the leaving; a second Android device can come in. The QR code by the camera → the app asks before pairing.

## 7. Screens and sizes (15 min)

54. **[first time]** A real phone standing: the top bar in two lines, the chain four to a line with the signal's line unbroken, "+ Path B", the actions that fit and "⋯".
55. **[first time]** The phone lying: Back visible, eight to a line; a text window with the keyboard open still shows the field and OK.
56. **[first time]** Phone: open a command of the Command Center → the window sits still (does not keep redrawing) and its fields keep one width.
57. **[first time]** Tablet standing: the chain fits one line of eight; turning the tablet in the middle of an edit loses nothing.
58. **[first time]** Drag a block by holding it to the folded path B on a phone → today it does not open: confirm that "Move" does it.
59. **[first time]** The redrawn Settings: the nine pages open; search; with the tablet in Portuguese everything is in Portuguese (change Android's language and open the app again); read the help lines and mark the wrong ones.
60. The icon on the tablet's home screen.

## 8. About, update, firmware (10 min; the last two in a session of their own)

61. **[first time]** About → Check for updates → "up to date" or the offer with what is new; "Not now" hides it until tomorrow. (Needs a published version.)
62. **[first time]** With a firmware that answers the features command (v5): About lists the features and the NAM slots. With v4: nothing shows and the app works the same.
63. **[first time]** About → Try a firmware from RAM: the five files, the plan, the run; switching the unit off and on undoes it. A session of its own, after it ran from the computer (`desk ramrun`).
64. **[first time]** The stock firmware 3.80 from RAM and a walk through the screens: what the app offers and the unit refuses.

## Count

64 items; 14 write the storage; 34 have never run on a unit. Without the last two: about 2 h 10 min.
