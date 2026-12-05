# Hassan's Snake — native Android (Kotlin), package com.hassan.snake

## What's new in this version
**Art upgrade** — every sprite was redrawn with proper layered shading, soft gloss
highlights, sparkle accents, and drop shadows (fixed a rendering bug where the old
highlights weren't blending correctly and looked like muddy gray blobs).

**Game modes** (pick on the menu):
- CLASSIC — walls kill you, the original ruleset
- WRAP — no walls; go off one edge and come out the other side
- TIME — 90-second time attack; rack up the highest score before the clock runs out

**Map themes** (pick on the menu): Garden, Desert, Ice, Neon — each recolors the
board and UI accent so it actually feels like a different place to play in.

**Everything from before is still here**: rank/EXP progression, local Top Scores
leaderboard, 8 achievements, difficulty modes (Easy/Normal/Hard), enemies that chase
you, rock obstacles, Golden Star / Shield / Freeze / Magnet power-ups, a Toxic Berry
hazard, combo multiplier, progressive speed, pause button, sound mute toggle, and
smooth interpolated snake movement.

## Get the APK via GitHub Actions (no local Android Studio needed)
1. Unzip this project if you haven't already.
2. On your existing GitHub repo's page, drag the SnakeAndroid folder's contents in
   again via "Add file > Upload files" — overwrites changed files, adds new ones.
3. Commit directly to main. Check the "Actions" tab — a build starts automatically.
4. When it finishes (green check), open the run, scroll to "Artifacts", and download
   snake-debug-apk. Unzip that to get app-debug.apk.
5. Copy the APK to your phone and tap it to install (allow "install unknown apps" if asked).

## Build locally instead
Open this folder in Android Studio (Hedgehog or newer), let Gradle sync, plug in your
phone (USB debugging on), press Run.

## Main files
- app/src/main/java/com/hassan/snake/GameView.kt — all game logic, rendering, menu, progression
- app/src/main/java/com/hassan/snake/MainActivity.kt — hosts the GameView full-screen
- app/src/main/res/drawable-nodpi/*.png — sprite art
- app/src/main/res/raw/*.wav — sound effects
