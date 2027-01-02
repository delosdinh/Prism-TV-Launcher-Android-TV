package com.prismtv.launcher.ui.settings

import com.prismtv.launcher.SettingsPage

/**
 * The short explanation under the artwork in Settings, for the focused row (as on tvOS). Rows made
 * per app, album, profile and so on share one line by their id's prefix.
 */
fun settingsHelp(page: SettingsPage, id: String?): String? = rawHelp(page, id)?.let(com.prismtv.launcher.Edition::text)

private fun rawHelp(page: SettingsPage, id: String?): String? {
    if (id == null) return null
    Exact[id]?.let { return it }
    Prefixes.firstOrNull { (prefix, _) -> id.startsWith(prefix) }?.let { return it.second }
    return when (page) {
        SettingsPage.About -> "About Prism TV Launcher and this TV."
        SettingsPage.Acknowledgements -> "What Prism TV Launcher is made with, and under which licences."
        else -> null
    }
}

private const val PicturesNeeded = "Save pictures to the TV's Pictures or Download folder to see them here."
private const val AllowPictures = "Lets Prism TV Launcher see the pictures saved on this TV."

private val Exact: Map<String, String> = mapOf(
    // Settings
    "profile" to "Who uses this TV: names, pictures, passcodes and the apps each person can see.",
    "appearance" to "Colour mode, Liquid or Frosted Glass, the glass colour, transparency and text size.",
    "home" to "Focus effects, the Top Shelf, widgets, the time pill and how apps are laid out.",
    "screensaver" to "What plays after a while without a button press: aerials, your pictures, both or plain black.",
    "keyboard" to "Prism Keyboard for every app: colours, auto-correction, predictions and dictation.",
    "smartHome" to "Your Home Assistant lights, switches, scenes and cameras in Control Centre.",
    "sh:searching" to "Home Assistant announces itself on your network. If it doesn't appear, choose Another Home Assistant.",
    "sh:other" to "Sign in to a Home Assistant that isn't listed: type its address on your phone or on the TV.",
    "sh:qr" to "Scan with your phone's camera and sign in to Home Assistant there. Your password stays between your phone and Home Assistant.",
    "sh:server" to "The Home Assistant your phone signs in to. You can change it on your phone too.",
    "sh:type" to "Type the address, such as 192.168.1.20:8123 or homeassistant.local:8123.",
    "sh:status" to "Prism TV Launcher connects while Control Centre is open, and lets go a couple of minutes after it closes.",
    "sh:show" to "Show your Home Assistant tiles and cameras to the left of Control Centre. Press Left from Power to reach them.",
    "sh:tiles" to "Choose up to 8 lights, switches, scenes and more. OK toggles one; hold OK on a light to change its brightness.",
    "sh:cameras" to "Choose up to 4 cameras. Their pictures refresh while Control Centre is open; OK on one plays it full screen.",
    "sh:address" to "Where Prism TV Launcher reaches Home Assistant on your network.",
    "sh:signout" to "Removes Home Assistant from Control Centre, and this TV's sign-in from Home Assistant.",
    "sh:loading" to "Asking Home Assistant for everything it has.",
    "sounds" to "Soft clicks and swishes as you move around, open and close things.",
    "language" to "The language of Prism TV Launcher's menus. Automatic follows the TV's own language.",
    "lang:auto" to "Prism TV Launcher speaks the TV's own language (Settings › System › Language), or English if it doesn't speak that one yet.",
    "apps" to "Choose which apps appear on the Home Screen.",
    "startupApp" to "Open an app automatically each time the TV starts, such as Kodi.",
    "iconPack" to "Use an installed icon pack's artwork for app banners.",
    "inputs" to "The TV's HDMI inputs as Home Screen tiles: show, hide or rename them.",
    "closing" to "Whether apps you swipe away in the App Switcher stop completely, and how Prism TV Launcher stops them.",
    "storage" to if (com.prismtv.launcher.BuildConfig.PLAY) "How much space is free, what each app takes up and when you last opened it. Delete the apps you don't use."
        else "How much space is free, what each app takes up and when you last opened it. Clear caches, or delete the apps you don't use.",
    "sg:space" to "Free space on the TV's own storage, where apps and their data live.",
    "sg:memory" to "Stops apps running in the background and frees memory, as in Control Centre. Nothing is deleted.",
    "sg:clearAll" to "Deletes every app's cache: files apps keep to open faster, and make again as needed. Their data and sign-ins stay. Uses Shizuku, root or USB debugging.",
    "sg:allow" to "Lets Prism TV Launcher count each app's data and cache, and see when you last opened it (Android's Usage Access, which Recent Apps uses too).",
    "sg:sort" to "Biggest first, the longest unopened first, or A to Z.",
    "sga:total" to "Everything the app takes up: the app itself, its data and its cache.",
    "sga:app" to "The app itself, as installed and updated.",
    "sga:data" to "What the app keeps: settings, sign-ins, downloads and offline files.",
    "sga:cache" to "Files the app keeps to open and play faster. It's safe to clear: the app makes them again as needed.",
    "sga:last" to "When the app was last on screen, from Android's records (they go back up to two years).",
    "sga:installed" to "When the app was installed on this TV.",
    "sga:updated" to "When the app was last updated.",
    "sga:version" to "The app's version.",
    "sga:clear" to "Deletes this app's cache. Its data, settings and sign-ins stay. Prism TV Launcher presses Clear Cache in Android's Settings for you (Power & Home Button), or uses root.",
    "sga:delete" to "Removes the app and its data (for an app built into the TV, its updates). Android asks you first.",
    "sga:info" to "The app's page in Android's Settings: force stop, permissions and clearing its data.",
    "a11y" to "Lets Prism TV Launcher handle the remote's Home button and power menu, and close apps completely, through Android Accessibility.",
    "homeOverride" to "Pressing Home on the remote comes back to Prism TV Launcher instead of the TV's own Home.",
    "startup" to "Shows Prism TV Launcher once after the TV starts, even when it isn't the default Home app.",
    "sleep" to "Turns the TV off after a set time. Select to choose how long.",
    "update" to "Check for and install new versions of Prism TV Launcher.",
    "pro" to "Wallpapers, widgets, icon packs, profiles, Screen Time and more, unlocked once for every TV on your Google account.",
    "pro:status" to "Prism Pro is bought once and stays with your Google account, on every TV signed in to it.",
    "pro:buy" to "Buy Prism Pro once through Google Play. It's yours on every TV signed in to the same Google account.",
    "pro:restore" to "Bought Prism Pro on another TV, or reinstalled? This asks Google Play again.",
    "backup" to "Save your settings, layout and folders to a file, or bring them back.",
    "companion" to "Scan a code with your phone to type on the TV, send photos and back up. It works on your home Wi-Fi only.",
    "cp:on" to "Lets phones that scanned this TV's code type, send photos and back up. It stays on your home network, encrypted, and listens only while it's in use.",
    "cp:none" to "Point your phone's camera at the code, then tap the link. Your phone needs to be on the same Wi-Fi as this TV.",
    "cp:forgetAll" to "Disconnects every phone. Each one needs to scan the code again.",
    "access" to "What Prism TV Launcher may see: notifications, recommendations, recent apps, pictures, the microphone and remote button presses.",
    "about" to "The version, this TV's details, memory use and the last problem Prism TV Launcher ran into.",
    "restart" to "Closes and reopens Prism TV Launcher. Your settings and layout stay as they are.",
    "reset" to "Puts every Prism TV Launcher setting and the Home Screen layout back to how they started.",

    // Home App
    "cl:recents" to "Clears every card from Android's own Recent apps screen (not Prism TV Launcher's). Needs Shizuku, root or the TV's debugging.",
    // Remote Buttons
    "remote" to "Change what your remote's app, colour and Guide buttons do, and what holding Home does.",
    "rb:a11y" to "Remote Buttons see your remote's buttons through Power & Home Button, before apps do. Turn it on first.",
    "rb:homeHold" to "Hold Home for a moment to open Control Centre, the App Switcher, Search or anything else, as on Apple TV.",
    "rb:add" to "Press the button you'd like to change, then choose what it does when pressed and when held.",
    "rbe:press" to "What a quick press does. Usual Action leaves the button as it was.",
    "rbe:hold" to "What holding the button for a moment does. Keeping the usual press as well needs Shizuku.",
    "rbe:remove" to "The button goes back to doing what it did before.",
    "rb:battery" to "Shows your remote's battery in Control Centre, and a banner when it's low. Reads it over Bluetooth, for remotes that report one.",
    "acc:bt" to "Lets Prism TV Launcher read your remote's battery over Bluetooth (Android calls this Nearby Devices). It doesn't scan for or connect to anything new.",
    // Screen Time
    "pr:screentime" to "A daily limit and downtime for this profile. When time's up, apps close and a passcode gives more time.",
    "st:limit" to "How long apps can be used each day. Time on the Home Screen doesn't count.",
    "st:downtime" to "Hours with no apps, such as bedtime. A passcode lifts it until it next starts.",
    "st:used" to "How long apps have been on screen today in this profile.",
    "st:left" to "Time left today before apps close.",
    "st:passcode" to "With a passcode on your profile, only you can give more time or change Screen Time.",
    // Home Screen extras
    "bannersOver" to "New notifications slide in at the top right over whatever you're watching, then slide away.",
    "snapshots" to "App Switcher cards show each app as you left it. A snapshot is taken as you press Home, kept on the TV and deleted when you swipe the app away.",
    "wp:aerial" to "Apple TV aerials play silently behind the Home Screen (with Card Spotlight, or with the Top Shelf off), moving on to a new shot by themselves, so Shuffle pauses while they're on. Lite Mode shows a still.",

    "homeApp" to "Which app the TV starts to and the Home button opens. Prism TV Launcher can set this itself, and put the TV's own launcher back.",
    "ha:prism" to "Home, startup and the remote's Home button open Prism TV Launcher. If Google TV keeps its own launcher, Prism TV Launcher can hide it.",
    "ha:stock" to "The TV's own launcher as the Home app. Choose it before uninstalling Prism TV Launcher.",
    "ha:restore" to "Puts the TV's own launcher back as the Home app (and shows it again if it was hidden), so you can uninstall Prism TV Launcher safely.",

    // Closing Apps
    "cl:full" to "Swiped-away apps are force stopped, so music and downloads stop too. They stay closed until you open them again. Off just frees their memory.",
    "cl:using" to "How Prism TV Launcher closes apps right now. Shizuku and root are instant; Power & Home Button presses Force Stop in Settings for you.",
    "cl:shizuku" to "Closes apps instantly and out of sight. Select to install and set up Shizuku, step by step.",

    // Shizuku
    "sz:install" to "Downloads the latest Shizuku from its official GitHub page and installs it. Android asks you to confirm.",
    "sz:debug" to "Shizuku is started through the TV's own debugging. Turn on Developer options, then USB debugging.",
    "sz:start" to "Starts Shizuku through this TV's debugging. The first time, the TV asks to allow it: tick Always allow.",
    "sz:allow" to "Shizuku asks whether Prism TV Launcher may use it. Then apps you swipe away close instantly.",
    "sz:boot" to "Shizuku stops when the TV restarts. Prism TV Launcher starts it again quietly, once it's set up.",
    "sz:open" to "Opens the Shizuku app: its status, and the apps allowed to use it.",
    "cl:a11y" to "Prism TV Launcher opens the app's page in Settings behind a still of the screen and presses Force Stop for you. It takes a moment.",
    "cl:root" to "On a rooted box, closes apps instantly with root. Your root manager asks once.",

    // Appearance
    "colour" to "Light, Balanced or Dark Settings, menus and pop-ups, or Automatic: Light by day, Dark at night.",
    "material" to "From clear Liquid Glass to opaque: what the Home Screen's glass is made of.",
    "glassColour" to "The Home Screen glass's tint: its own, the same as System Colour, or none.",
    "uiBlur" to "What's behind Settings: a plain colour, or the Home Screen, blurred. Pop-ups are always blurred.",
    "ui:High" to "Settings and pop-ups show the most of what's behind them.",
    "ui:Medium" to "A balance between seeing through and reading easily.",
    "ui:Low" to "Settings and pop-ups are the most solid and easiest to read.",
    "textSize" to "Makes Prism TV Launcher's text larger or smaller.",
    "lite" to "Trades blur, refraction and some animation for speed on slower boxes.",

    // Home Screen
    "fx:Grow" to "The focused app grows.",
    "fx:GrowShrink" to "The focused app grows and the others shrink back a little.",
    "fx:Lift" to "The focused app lifts with a moving shine, like tvOS.",
    "wobble" to "The focused app leans as you move and nudges at the edges.",
    "hero" to "The large artwork area at the top of the Home Screen.",
    "topShelf" to "Full-screen artwork behind everything, or a Card Spotlight above the dock.",
    "source" to "Top Shelf artwork from apps' recommendations, or from their own branding.",
    "logos" to "Shows a film or show's title logo instead of plain text, where there is one.",
    "autorotate" to "Moves to the next Top Shelf item every few seconds.",
    "recs" to "Lets Prism TV Launcher read the cards apps publish, for the Top Shelf and widgets.",
    "wallpaper" to "The picture (or aerial) behind the Home Screen, with Card Spotlight or with the Top Shelf off. Full Screen fills the screen with each title's artwork instead.",
    "widgets" to "Rows of cards from apps, such as Continue Watching, above or below the dock.",
    "weather" to "Shows the temperature and conditions in the time pill.",
    "tempUnit" to "Celsius or Fahrenheit.",
    "wifi" to "Shows the Wi-Fi signal in the time pill, and a crossed-out Wi-Fi when the TV is offline. Nothing shows when the TV is wired (Ethernet).",
    "notif" to "Lets Prism TV Launcher show notifications and Now Playing in Control Centre.",
    "columns" to "How many apps fit in each row.",
    "labels" to "When app names show under the apps.",
    "resetLayout" to "Puts apps back in their original order and removes folders.",
    "demo" to "Sample apps and artwork, for trying Prism TV Launcher out.",

    // Screensaver
    "ss:show" to "Starts the screensaver now.",
    "ss:after" to "How long without a button press on the Home Screen before it starts.",
    "ss:media" to "Holds the screensaver back while music or a video is playing.",
    "ss:source" to "Apple TV aerials, Prism's own scenes, your pictures, a shuffle of them all, or Black: nothing on the screen at all, best for an OLED TV.",
    "ss:pictures" to "Which of your pictures to show: all of them, whole albums or single pictures.",
    "ss:location" to "Shows where each aerial was filmed, or the scene's name.",
    "ss:clock" to "Small shows the time in the top corner. Large adds the date at the top left, and Centred puts a big time under the date, like a lock screen.",
    "ss:weather" to "Shows the temperature and conditions beside the clock, from Open-Meteo for the TV's area (no account or location access needed).",
    "ss:nowPlaying" to "Shows the song or show that's playing, with its artwork, while it plays. Uses Notification access, like Control Centre. Over music, the screensaver only starts by itself with Wait While Media Plays off.",
    "ss:quality" to "The aerial video resolution. Automatic picks the best your TV can play.",
    "ss:range" to "SDR, HDR10 or Dolby Vision aerials.",
    "ss:save" to "Keeps the Home Screen's aerials on this TV as they first play, so they don't download again each time round (a 4K aerial streams about 4 to 5 GB an hour). One is swapped for a new one each day. Uses at most a quarter of the free space; Off streams them and frees the space.",
    "ss:system" to "Use Prism Aerials as Android's own screensaver, so it also runs over other apps.",
    "sp:all" to "Show every picture on the TV.",
    "sp:allow" to AllowPictures,
    "sp:usb" to "Opens Android's folder picker: plug in the drive, find it there and choose a folder on it. Its pictures are shown from the drive, not copied to the TV.",
    "sp:none" to PicturesNeeded,

    // Keyboard
    "kb:system" to "Use Prism Keyboard for typing in every app.",
    "kbColour" to "The keyboard's colour. Automatic follows System Colour; Clear is clear Liquid Glass.",
    "kbLayout" to "QWERTY, or ABC: A to Z six across like Apple TV, with abc / 123 switches on top and space, delete and clear below.",
    "kbField" to "The colour of the text box above Prism's own keyboard. Other apps draw their own.",
    "kb:autocorrect" to "Fixes common typos as you type.",
    "kbLangs" to "The languages Prism Keyboard types in, each with its own words, predictions and letters. With more than one, the globe key switches between them.",
    "kbl:en" to "QWERTY.",
    "kbl:es" to "QWERTY with ñ. Words typed without their accents get them (tambien → también).",
    "kbl:fr" to "AZERTY. Words typed without their accents get them (ecole → école), and c'est, j'ai without the apostrophe too.",
    "kbl:de" to "QWERTZ with ü, ö and ä. Nouns get their capital (haus → Haus), and strasse becomes Straße.",
    "kbl:pt" to "QWERTY with ç, Brazilian spelling. Words typed without their accents get them (nao → não).",
    "kb:predictive" to "Suggests words above the keyboard as you type, and the likely next word after a space (learning the phrases you use, on this TV only).",
    "kb:mic" to "Lets the keyboard's microphone key use the remote's microphone for dictation.",

    // Privacy & Access
    "usage" to "Lets Prism TV Launcher see which apps you used recently, for the App Switcher.",
    "acc:photos" to "Lets Prism TV Launcher use your pictures for wallpapers, the screensaver, banners and profile pictures.",

    // Open at Startup
    "su:delay" to "How long to wait after the TV starts before opening the app.",
    "su:off" to "Prism TV Launcher stays on the Home Screen when the TV starts.",

    // Inputs
    "in:none" to "Only TVs with HDMI inputs have these. Streaming boxes don't.",

    // Backup & Restore
    "bk:now" to "Saves a backup to Download › Prism TV. A file manager can copy it to another TV.",
    "bk:pick" to "Restore a backup from anywhere on the TV, with Android's file picker.",
    "bk:none" to "Back up first, and your backups will be listed here.",

    // Icon Pack
    "ip:none" to "Apps use their own banners.",
    "ip:hint" to "Icon packs from the Play Store will be listed here.",

    // Banner
    "bn:default" to "The app's own banner (or its icon pack's).",
    "bn:allow" to AllowPictures,
    "bn:none" to PicturesNeeded,

    // Profiles
    "pr:add" to "Add someone with their own name, picture, passcode and restrictions.",
    "pr:wake" to "Shows Who's Watching? when the TV wakes up.",
    "pr:start" to "Shows Who's Watching? when the TV starts up. An app set to open at start-up waits until someone's chosen.",
    "pr:edit" to "Change this profile's name and picture.",
    "pr:passcode" to "A 4-digit passcode needed to switch to this profile.",
    "pr:restrict" to "Choose which apps this profile can see.",
    "pr:kids" to "Big tiles with only the apps you allow, and no sidebar or Settings. Leaving it, or opening Settings, needs a grown-up's passcode. Apps installed later stay out until you allow them.",
    "pr:delete" to "Removes this profile. Your apps and Home Screen stay as they are.",
    "rs:all" to "Allow or block every app for this profile at once.",

    // Profile
    "pf:name" to "The name shown in the time pill, the sidebar and Control Centre.",
    "pf:google" to "The Google account this TV is signed in with, in the TV's own settings (on older Android TV, Settings › Accounts & Sign In).",
    "pf:allow" to AllowPictures,
    "pf:none" to PicturesNeeded,

    // Wallpaper
    "wp:shuffle" to "Changes the wallpaper on a timer, from every 30 seconds to daily.",
    "wp:allow" to AllowPictures,
    "wp:none" to PicturesNeeded,

    // Widgets
    "w:order" to "Change the order of the widget rows.",
    "w:none" to "Apps that publish cards will have rows here.",
    "wd:place" to "Above the dock, below it, or off.",
    "wd:all" to "Show cards from every app in this row.",
    "wo:none" to "Turn on two or more widgets to arrange them.",

    // Media Servers
    "media" to "Continue Watching and Next Up from your own Plex, Jellyfin or Emby server, as widget rows.",
    "ms:add:Plex" to "Sign in with a code at plex.tv/link: nothing to type on the TV. Shows Continue Watching from your servers and your Watchlist.",
    "ms:add:Jellyfin" to "Finds Jellyfin on your network. Sign in with Quick Connect (a code you enter in Jellyfin), or a password.",
    "ms:add:Emby" to "Finds Emby on your network, then signs in with your Emby user and password.",
    "ms:address" to "Type the server's address, such as 192.168.1.20 or nas.local:8096.",
    "ms:again" to "Make sure the server is on and on the same network as the TV, then search again.",
    "ms:searching" to "Looking for servers on your network.",

    // Software Update
    "upd:check" to "Checks for a new version, or installs one that's ready.",
    "upd:auto" to "Checks for updates on its own.",
    "upd:channel" to "Stable gets finished releases. Testing also gets test builds, which can have problems.",
    "upd:ver" to "The version installed now.",

    // About
    "i:glass" to "How Liquid Glass is drawn here: a refraction shader on Android 13 and later, refraction bands before that.",
    "i:memory" to "How much memory Prism TV Launcher is using now.",
    "i:crash" to "Details of the last problem, to help fix it.",
    "i:legal" to "The typeface, word lists, sounds and software Prism TV Launcher is made with, and their licences.",
    "i:tour" to "Walks through setting up this TV again: the Home button, notifications, cards from your apps, a look and Prism Pro.",
    // Acknowledgements
    "ack:inter" to "Typeface by Rasmus Andersson (rsms.me/inter). Licence: SIL Open Font License 1.1 (openfontlicense.org).",
    "ack:wordfreq" to "Word frequencies from wordfreq by Robyn Speer (github.com/rspeer/wordfreq), CC BY-SA 4.0. Prism TV Launcher's word list, adapted from it, is shared under the same licence.",
    "ack:ngram" to "From the Google Books Ngram Corpus, as published by orgtre/google-books-ngram-frequency on GitHub; German capitals from the corpus itself. Licence: CC BY 3.0.",
    "ack:kbsentences" to "Spanish, French, German and Portuguese phrases and capitals from Mozilla Common Voice sentences (CC0) and Universal Dependencies treebanks: Portuguese GSD and Bosque, German GSD (CC BY-SA 4.0) and Portuguese Porttinari (CC BY 4.0).",
    "ack:sounds" to "Prism TV Launcher's navigation sounds, from the Prism TV Originals 1.6.2 pack. Licence: GPL 2.0 or later; their generator is in the project's tools/ui-sounds folder.",
    "ack:androidx" to "Google's Android Jetpack libraries, including Jetpack Compose. Licence: Apache License 2.0 (apache.org/licenses/LICENSE-2.0).",
    "ack:media3" to "Google's Media3 (ExoPlayer) plays the aerials and Home Assistant cameras. Licence: Apache License 2.0 (apache.org/licenses/LICENSE-2.0).",
    "ack:zxing" to "ZXing (\"Zebra Crossing\", github.com/zxing/zxing) draws the QR codes for Phone Companion and for signing in to Home Assistant. Licence: Apache License 2.0 (apache.org/licenses/LICENSE-2.0).",
    "ack:kotlin" to "The Kotlin language and libraries by JetBrains. Licence: Apache License 2.0 (apache.org/licenses/LICENSE-2.0).",
    "ack:tweetnacl" to "TweetNaCl.js by Dmitry Chestnykh and Devi Mandiri, after TweetNaCl by Daniel J. Bernstein and others, encrypts Phone Companion on your phone. Public domain (Unlicense).",
    "ack:shizuku" to "The Shizuku API by RikkaApps (github.com/RikkaApps/Shizuku-API). Licence: Apache License 2.0 (apache.org/licenses/LICENSE-2.0).",
    "ack:apple" to "Apple TV and tvOS are trademarks of Apple Inc. Prism TV Launcher isn't made by or affiliated with Apple. Aerial videos stream from Apple's servers.",
)

/** Lines shared by rows made per app, album, profile, picture… (checked in order). */
private val Prefixes: List<Pair<String, String>> = listOf(
    "pro:what:" to "Part of Prism Pro. Everything else in Prism TV Launcher stays free.",
    "ms:acct:" to "Signed in on this TV, kept encrypted. Select to sign out.",
    "ms:found:" to "Sign in to this server.",
    "cp:phone:" to "Select to forget this phone. It can scan the code again at any time.",
    "lang:" to "Prism TV Launcher's menus in this language, whatever language the TV itself uses.",
    "sh:found:" to "Sign in to this Home Assistant with your phone.",
    "sh:t:" to "Show this in Control Centre's Home column (up to 8).",
    "sh:c:" to "Show this camera in Control Centre (up to 4). OK on it there plays it full screen.",
    "app:" to "Show or hide this app on the Home Screen.",
    "sg:app:" to if (com.prismtv.launcher.BuildConfig.PLAY) "What the app takes up and when you last opened it. Select it for more, or to delete it."
        else "What the app takes up and when you last opened it. Select it to clear its cache or delete it.",
    "rb:btn:" to "What this button does when pressed, and when held.",
    "rb:level:" to "This remote's battery, as it last reported. Select to read it again now. Some remotes don't report one.",
    "ra:app:" to "The button opens this app.",
    "ra:" to "What the button does.",
    "su:app:" to "Opens this app each time the TV starts.",
    "in:show:" to "Show or hide this input on the Home Screen.",
    "in:name:" to "Give this input your own name, like PlayStation 5.",
    "bk:file:" to "Restores this backup, replacing your current settings and layout.",
    "ip:" to "Uses this pack's artwork. Apps it doesn't cover keep their own banners.",
    "bn:photo:" to "Use this picture as the app's banner.",
    "pr:switch:" to "Switch to this profile. A profile with a passcode asks for it.",
    "rs:" to "On shows this app on this profile, and off hides it. For a Kids Home, only the apps turned on appear.",
    "sp:folder:" to "Show the pictures in this folder and the folders inside it. While the drive is unplugged, they're left out.",
    "sp:album:" to "Show every picture in this album.",
    "sp:photo:" to "Show this picture.",
    "pf:preset:" to "Use this avatar as your profile picture.",
    "pf:photo:" to "Use this picture as your profile picture.",
    "wp:scene:" to "Use this Prism scene behind the Home Screen.",
    "wp:photo:" to "Use this picture behind the Home Screen.",
    "wd:app:" to "Show cards from this app in this row.",
    "wo:" to "Move this row up or down.",
    "w:" to "Show this row of cards above or below the dock, or hide it.",
    "i:" to "About this TV and Prism TV Launcher.",
)
