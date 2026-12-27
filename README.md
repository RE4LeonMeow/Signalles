<p align="center"><img src="logo.png" alt="Signalles" width="640"></p>

Signalles is an unofficial native port of SIGNALIS for Android. It runs the game's own code directly on your phone, with touch controls, controller support and a launcher in the style of the game.

**1.01** · SIGNALIS 1.4 · Android arm64 · `xyz.signalis.meow`

This repository contains the source code and launcher assets. The game, update, keys and APK are separate.

## Requirements

- Android 10 or later on a 64-bit ARM phone with Vulkan.
- Your own SIGNALIS base game, the 1.4 update and your prod.keys.
- About 5.5 GB of free space.

## Getting started

1. Install the APK and open Signalles.
2. Open **Import → NSP Files** and tap **Choose File**. Pick the base game, the update and prod.keys, one at a time.
3. Tap **Install NSP** and keep the app open. It can take a while.
4. Tap **Play**.

Your files are only read on your phone and never uploaded. Updating the APK keeps your game and saves.

## Which settings should I use?

Start with **Options → Graphics → Preset → Auto**. It picks the settings for your phone.

If the game runs slowly:

- Turn off power saving on your phone.
- Set **Frame Target** to 30 FPS.
- Close other apps and let the phone cool down.
- Try another driver under **Drivers**. If it doesn't start, Signalles goes back to the System driver.

The game runs in 720p by default, like a handheld Switch. You can set **Options → Display → Render Scale** to 1080p. That's the game's own docked mode, not upscaling. Edges get a bit cleaner and it uses more GPU. The rooms look almost the same, SIGNALIS draws them as low resolution pixel art on purpose.

The **Your Phone** box in Options shows your free RAM, power saving and heat.

## Controls

Touch controls are on by default. You can move, resize or hide them in **Options → Controls → Touch Editor**, and change how see-through they are with **Opacity**.

Controllers work in the game and in the launcher. To change buttons, open **Controller Editor**, pick a game button and press the one you want on your controller. Hold a row to clear it.

To leave the game, tap the menu button at the top and choose **Game → Return to launcher**. Save first.

## Saves

Open **Import → Saves** to back up your save as a ZIP or to load one. A SIGNALIS save dumped from a Switch works too, put it in a ZIP first.

An imported save is used the next time you tap **Play**. Your old save is kept: open the menu in the game and choose **Game → Import save** to get it back.

## Something went wrong?

Open **Options → Logs** and tap **Share Log** or **Save Log As**. The log has your phone model, settings and the last two game runs. File paths are removed, but have a quick look before you send it.

If the graphics driver crashes, Signalles switches to safer graphics the next time you start the game.

## Building from source

You only need this if you want to change the code. To play, just use the APK.

You need Windows x64, JDK 17, .NET 10, Android NDK r27c, Android platform 35 and build tools 34 or newer. Set `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_NDK_HOME` and `DOTNET_ROOT` to where you installed them. Use the Python that comes with the NDK.

Put these next to the project folder:

- `nx2android-v0.5.0-windows-x64.zip`
- `MikuXandroidevolved.zip` and `MikuXAndroid-Port-Kit.zip`
- `malisx2-0.7.3-f9d671ef62.zip`

Set `SIGNALLESS_DRIVERS` to the folder with your Turnip ZIPs. The file names and checksums are in `build.py`.

Then run these from the project folder:

1. Unpack and build the engine.

```powershell
python build.py --native-only
```

2. Build the shader tool that runs on the phone. Add the NDK's `toolchains\llvm\prebuilt\windows-x86_64\bin` folder to `PATH` first.

```powershell
dotnet publish native\shaderinstall\shaderinstall.csproj -c Release -r linux-bionic-arm64 "-p:RyuSrc=$PWD\local\nx2android\nxnative\dm\third_party\ryujinx" -p:DisableUnsupportedError=true -p:PublishAotUsingRuntimePack=true -p:NuGetAudit=false -o local\shaderinstall\android
Copy-Item local\shaderinstall\android\shaderinstall local\shaderinstall\android\libshaderinstall.so
```

3. Prepare the game data from your own extracted copy of SIGNALIS 1.4, then make the install recipes from it.

```powershell
python tools\game_data.py all --input "C:\path\to\your\extracted game"
python tools\make_recipes.py
```

4. Build the APK. It ends up in `build`.

```powershell
python build.py
```

The first build makes its own signing key in `local`. An APK signed with a different key can't update the official one. Never upload `local`, `build`, your keys or your game files.

## Credits

Made by 4wu4 (RE4LeonMeow). SIGNALIS is by rose-engine.

- [nx2android](https://github.com/shirai91/nx2android) by shirai91 and contributors, built on nxnative by seedds
- MikuXandroidevolved and MikuXAndroid Port Kit
- Ryujinx shader translator
- [MaliSX2](https://github.com/bmdhacks/malisx2) by bmdhacks, [PanVK for Mali](https://github.com/JimVulkan/mali-panvk) by JimVulkan, and the Turnip drivers
- Silver font by [Poppy Works](http://poppy.works/)

AI was used to help optimize the port and to find and fix major bugs. Signalles is AI-assisted, not vibecoded.

Playtesters: tokyoteddybear_, natnat11191010, ItzRealNiko, itsjordancore, arepademortadela, alrfahad, volatlaxolotl, pinapile383, 250bomboclat_chickennuggets, kittyomaybe and inarione1. Thank you!

Dedicated to vee.