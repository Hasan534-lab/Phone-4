Phone - fake call app (Android Studio project)

BUILD THE APK
1. Install Android Studio (free), then File > Open and pick this "PhoneApp" folder.
2. Wait for Gradle sync to finish (needs internet the first time).
3. Build > Build APK(s). Click "locate" in the popup to find app-debug.apk.
4. Copy the APK to the phone and install it (allow "install unknown apps").

FIRST RUN ON THE PHONE
- Allow Camera, Microphone and Notifications when asked.
- Settings tab > Shortcut > Accessibility service > Open, then turn "Phone" on.
- Settings tab > Shortcut > Keep running > Open, and allow background activity
  (Huawei: also Settings > Battery > App launch > Phone > manage manually, allow all).
- Android 14: if the call does not appear over the lock screen, allow
  "Full screen notifications" for the app in system app settings.

SHORTCUT
Screen off, press the chosen volume button the chosen number of times quickly.
After the Delay set in the app the incoming call appears.
Button, presses, on/off and "only when screen is off" are in Settings > Shortcut.

The app UI is app/src/main/assets/index.html (same page as the web test version).
