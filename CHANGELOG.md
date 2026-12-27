# Changelog








## 0.5.1-beta.6
- Paper Fold has new light and shadows. One lamp stays fixed over the screen, 25 degrees down and 30 degrees right of straight above. Each side gets as much light as it faces the lamp, and a standing side throws its real shadow, up and to the left: sharp at the crease, soft at its far edge.
- New default speeds: Moving 2.0×, Folding 1.2×, Falling Into the Bin 2.0×. A speed you have set yourself stays.
## 0.5.1-beta.5
- The live activity goes away after 2 minutes without a new snip or a touch in its tray (it was an hour).
## 0.5.1-beta.4
- Animation speeds, in Settings, Save and Delete Animations: Moving and Folding (Paper Fold) for saving, and Falling Into the Bin for deleting. Each from half to double speed.
- Fixed: a see-through snip turned solid at once when it was saved or thrown away. It now eases.
## 0.5.1-beta.3
- Trash: the snip hops up a little, then falls into the bin, faster and faster, like a ball into a basket. A stack's snips follow one another. The bin takes the knock, its lid falls shut, and the comic smoke now puffs up around the bin.
- Paper Fold: the snip already falls while it folds the second time. Each fold has its shadows: the turning side darkens, its shadow runs over the side it lands on, and the back lets the picture shine through a little.
- Fixed: a snip dropped on a bubble grew a little at the first moment.
## 0.5.1-beta.2
- Fixed: resizing, stacking and tap animations ran only a quarter of the way and then jumped to the end. They now play in full. This was the cause of the "too fast" and janky moves since 0.5.0-beta.4.
- Stacks, made new. A stack is one thing now: the snips stand in a line going away from you.
  - Make one: hold a snip over another for a moment. The other steps back to make room; let go. Or use Stack All in the long-press menu.
  - Change the front snip: tap for the next one, which comes forward while the old one passes by you. Or slide along the dots under the stack: they open into small pictures, and the stack runs with your finger to any snip, either way.
  - Unstack spreads the snips out in a wave. The accent glow, tilted snips and trailing pile are gone.
- Save: six animations (Bubble Hug, Pocket, Droplet, Camera Roll, Paper Fold, Dots), each ending in a check. Shuffle plays a different one each time; pick one in Settings, Save Animation. The vacuum is gone.
- Recent snips: hold one to pick several, numbered in the order you tap them. Stack puts them on screen as one stack, the first in front. New Copy button: copies the picked snips, or the newest one.
- Settings, Live Activity: its switch, its permissions, and what starts it: every new snip, a new Recent Snips tile, holding the edge handle, or holding Snipper's icon.
## 0.5.1-beta.1
- Live History: after you take a snip, your recent snips stay in the status bar as a live activity (an ordinary silent notification before Android 16). Tap it and a glass tray opens under the status bar: swipe through your last 20 snips and tap one to put it in the middle of the screen.
- Its buttons: Browse opens the tray, New Snip takes another one, Close History ends it until your next snip. It also ends by itself an hour after the last snip.
- On a locked phone the tray doesn't open. Live History has its own switch in Settings, History. It needs notifications allowed.
## 0.5.0-beta.9
- Fixed: the automatic update check never ran on Android 14 and newer. It now starts by itself after this update. Check Now always worked.
- For this, Snipper can now see whether the phone is online (Android's "view network connections", no question asked).
## 0.5.0-beta.8
- Stacks: tap a stack to bring the next snip up (the swipe is gone, and so is its setting). The old top drifts off as it fades into a soft blur, the next rises out of a blur and sharpens, and the rest move up one by one like a wave, on smooth iOS-style curves. The old snip goes to the back only once it can't be seen, then eases in there, so nothing snaps to the front.
- A quick tap no longer starts the hold animation; it begins only once you are clearly holding.
- Animations no longer stutter at the start: the layer they are drawn on is ready as soon as you touch a snip, and a move waits for it before it starts.
## 0.5.0-beta.7
- Stacks: the start of your gesture decides what it does. A quick sideways start swipes: only the top snip follows your finger, leaning like a card, and the stack stays put; let go past about a third of its width, or flick, and it flies to the back while the next one comes up. Any other start moves the whole stack, and never turns into a swipe when you let go, so nothing jumps any more.
- New setting, Tap Stack to Change Snip (Snips section): a tap brings the next snip forward. Off by default.
## 0.5.0-beta.6
- Resizing, stacking, flicking and saving no longer sway or jump: snips are drawn on one still layer while they animate, so their windows never move under the picture.
- The snip you hold over another now glows itself, with a wider glow and rings of halftone dots that ripple gently.
- Saving: no white flash. The snip is sucked into the Save bubble like a vacuum cleaner: it slides in whole and narrows only at the nozzle.
- Trash smoke: three cloud styles (puffy, slim with swirls, round curls), fewer clouds, 24 frames a second, each unfolding like folded paper; about a second long.
- Dragging two snips at once shows only one set of bubbles.
## 0.5.0-beta.5
- Comfortable Size (was Original Size): a small snip grows and a big one shrinks to a size that suits your screen; tap again to go back.
- The long-press menu now has Copy, Share, Comfortable Size, Opacity and Click-Through. Save can be added back in Buttons.
- Bubbles: Trash on the left, QR in the middle, Save on the right. Close is now a trash bin whose lid hops open when a snip is over it.
- Drop a snip or a whole stack in the bin: they pop into a puff of comic smoke. Drop on Save: each snip pours into the bubble like a genie. The bubbles stay until it's done. Snips no longer fade over the bubbles.
- Stacks: the snip you hold over another makes it glow softly in your accent colour; dropping it there flashes the glow, then it fades. Five snips show, each at its own angle and closer to its own size. The pile trails behind when you drag the top. Flick the top and it's thrown aside, as far as you flicked, then slides to the back while the next one rises.
- In a stack, a see-through top hides the snips behind it.
- Resizing no longer sways. Every snip has the same rounded corners, and a stronger shadow.
- Updates: new Beta Versions switch, to get beta builds too.
- Crop screen: a lighter blur that fades in from the area's edges, a lighter dim, fainter and thinner guidelines, and Corner Brackets centred on the frame line.
## 0.5.0-beta.4
- Trace is now called Snipper. The Snip shortcut and the app-list entry are just called Snip. Saved snips go to Pictures/Snipper.
- Stack snips: drag a snip onto another. The snips behind are fitted inside the top one, whatever their shape, and peek out above it, so every one stays visible (the three most recent show). Drag the top to move the whole stack; flick it left or right to bring the next snip forward at its own size. Long-press, then Unstack, to spread them out again.
- Original Size (button or double-tap) now animates in one smooth spring instead of stepping.
- Dragging a snip no longer stutters while the buttons come up: their glass blur is prepared once in the background.
- QR now sits left of Save at the bottom. The buttons rise out of a soft blur and sharpen as they settle, with motion blur while they move, and their area is taller so they are never cut off.
- A single snip (or a stack's top) has only its soft shadow, no edge line; the snips behind a stack's top get a thin light edge, exactly on the picture's edge.
- Fixed: with Shadow off, a cut-off dark shadow still showed around snips.
- Crop screen: the dark part is also blurred, so only the selected area stays sharp. New selection style, Corner Brackets. The guidelines are fainter in the handle style.
## 0.5.0-beta.3
- Resize the selected area with two fingers, anywhere on the screen. Useful when its edges are at the screen edge, where Android's Back gesture takes over.
- Dropping a snip on Save now saves it and closes it.
- Save is also back in the long-press menu, and keeps the snip on screen.
## 0.5.0-beta.2
- Fixed: after a quick flick, small half-hidden buttons could stay stuck at the bottom of the screen.
## 0.5.0-beta
- Beta. Drag a snip and Save, QR and Close rise at the bottom of the screen; drop the snip on one to use it. After Save or QR the snip returns to where it was.
- Keep the snip on Close for a moment to close all snips.
- The long-press menu now has Copy, Share, Original Size, Opacity and Click-Through.
## 0.4.10
- Fixed: the update check could say "Up to date" when a newer version was out. When GitHub's API refuses (its hourly limit), the check now asks the releases page instead, which has no such limit.
## 0.4.9
- Sliders tick under your finger again: they now use the vibration motor directly, so it works on every phone.
## 0.4.8
- Check Now: the limit is 3 GitHub checks in 3 minutes (was 30).
## 0.4.7
- New Fog icon: the vertical line crosses over the horizontal one, white at the top and fading smoothly into frosted glass. It is now the default icon.
## 0.4.6
- Check Now asks GitHub at most 3 times in 30 minutes while you are up to date; more taps show the last answer. If GitHub doesn't answer, a check from the last hour is shown instead of "Couldn't check".
## 0.4.5
- The glow behind the icon in Settings is the icon's own colour instead of the phone's theme colour.
## 0.4.4
- New icon, Frost: a teal-to-blue square with frosted crop lines. Pick another in Settings › App Icon: Fog (white lines that fade into mist) or the old Peel.
- Your home screen icon may need adding again once after this update.
- The card at the top of Settings shows the icon without its dark tile.
## 0.4.3
- The logo in the card at the top of Settings is twice as big.

## 0.4.2
- Themed icon: the folded corner now has its own darker tone, between the background and the card, so the fold stands out.

## 0.4.1
- New app icon: a glossy teal tile with its corner peeling up, with a ColorOS themed version. The card at the top of Settings shows it too.
- Credits at the bottom of Settings: who made Trace, a link to the source on GitHub, and what it is built with.

## 0.4.0
- Keeper is now called Trace. Everything else stays: your settings, snips and History, and updates install over the old app.
- Saved snips now go to Pictures/Trace.
- Trace is open source under GPL-3.0.

## 0.3.9
- Fixed: after you moved the selected area, the blur behind the crop screen's X and pin buttons turned into a plain tint.

## 0.3.8
- Cropping Guidelines are now off by default.
- Cleaner Settings: no description under Enabled and Shortcut Guide.

## 0.3.7
- New Setup Guide on first launch: permissions, keeping Keeper running in the background (Android's battery exemption plus the exact steps for your phone: ColorOS, OxygenOS, realme UI, Samsung One UI, Pixel, Xiaomi, vivo, HONOR and Huawei), then picking a shortcut.
- Settings shows a Setup card with a Battery: Unrestricted step whenever Keeper is still restricted.
- New Advanced › Show Setup Guide (asks first), to see Keeper the way a new user does.

## 0.3.6
- New Enabled switch at the top of Settings: off hides every snip (they come back when you switch on) and every shortcut opens Keeper instead.
- Updates now shows the patch notes of your version (and of the new one when an update is waiting).
- New Advanced › Version History: every Keeper version and what it changed.
- The Close All confirmation panel now shrinks smoothly to fit, and its blur stays in place.

## 0.3.5
- Hold the red X in a snip's menu (with two or more snips on screen) to close them all: the menu turns into a red "Close All" button to confirm, and the snips leave in a quick cascade.

## 0.3.4
- Starting a snip: snips already on screen (and the edge handle) now fade out quickly instead of vanishing, then the screen darkens.

## 0.3.3
- Starting a snip: the screen now darkens softly in about a third of a second instead of jumping.

## 0.3.2
- Holding a snip now feels like the original 3D Touch: it sinks fast, swells slowly while you hold, then gets a quick springy lift as the menu blooms out of it, fast and out of a blur.
- The menu's blur snapshot is taken during the hold, so the menu opens without waiting.

## 0.3.1
- Fixed: the long-press menu's glass panel stretched down the whole screen.
- New Advanced page: Back Up Settings, Import Backup, and Reset App Settings (asks first).
- The edge handle can sit on the left or right edge (Settings › Edge Handle).
- New defaults: Snip in App List on, Snap to Edges 12 dp, thin white border selection.

## 0.3.0
- The long-press menu and the crop screen's buttons are now ColorOS glass: a real blur of what is behind them, a light or dark tint that follows your phone, and round buttons that sink under your finger.
- The crop screen's pin button uses your phone's accent colour; Close in the menu is red.
- New: Settings › Menu Buttons, to choose which buttons the long-press menu shows.

## 0.2.3
- The snip entrance starts smaller (60%), so it grows more before its small bounce.

## 0.2.2
- New snip entrance, inspired by the original 3D Touch peek: the snip comes into focus out of a blur and grows with a small springy bounce.
- Crop screen: a double-tap on the dark part now pins the area too (as well as inside it).
- Crop screen: a long-press dismisses Keeper.

## 0.2.1
- Fixed: a snip you moved was cut off and only showed over the spot it was taken from.

## 0.2.0
- Settings rebuilt in the ColorOS 17 style (like Ambient), with an icon on every row and a minimal Keeper card on top.
- More ways to start a snip: Snip in the app icon's long-press menu, an optional Keeper Snip app (for Samsung's side key, Pixel Quick Tap, automation apps), an optional edge handle, and a Shortcut Guide for ColorOS, Samsung, Pixel and Xiaomi.
- Crop: dragging outside the area now moves it instead of starting a new one. New: cropping guidelines, two selection styles, snap to screen edges, keep the previous crop area.
- Snips: Original size button in the long-press menu, rounded corners and shadow switches, smoother springy animations (flick a snip and it glides), Enable Animations switch.
- New: screenshot delay, copy to clipboard after a snip, keep or replace old snips, History (with limit and delete), QR code reading with optional auto-open in the browser and auto-remove.
- In-app updates: Settings › Updates checks GitHub, downloads, verifies Keeper's key and installs.

## 0.1.0
- First version. Snip any part of the screen from the Quick Settings tile or the accessibility shortcut, then keep it floating on top of everything.
- Pins: drag to move, pinch to resize, double-tap to reset the size, long-press for copy, save, share, opacity, click-through and close.
- Pins come back after a reboot or a restart of the service.
