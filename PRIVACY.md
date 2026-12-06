# TapNap Privacy Policy

_Last updated: 6 December 2026_

TapNap is an Android app that lets you double-tap your home screen to lock your phone, and double-tap your lock screen to turn the display off.

## The short version

TapNap does not collect, store, sell or share any personal data. It has no internet access.

## Accessibility Service

TapNap uses Android's Accessibility Service API. This is the only way Android lets an app detect taps on the home screen and lock the phone. With this permission, TapNap:

- checks which kind of screen is in front: the home screen, the lock screen or another app;
- notices when a finger touches the screen. It does not learn where the touch landed;
- checks whether a touch was a tap, or a swipe or button press, using the system's click and scroll events;
- checks whether specific system screens are open, such as the app drawer, recent apps, notification shade or PIN entry, so it doesn't act there;
- runs the action you chose, such as locking the screen, taking a screenshot or switching the flashlight.

**Only if you turn on the optional status-bar double-tap**, TapNap also:

- checks which app is in front (its package name), so it can skip games and apps you exclude;
- places an invisible strip over the status bar while an app is open, and passes single taps on it through to the app underneath.

The name of the app in front is used only at that moment, on your phone. It is never logged, stored or sent anywhere.

TapNap does **not** read text on your screen. It does not record what you type, and does not monitor which apps you use. Nothing it observes is stored or leaves your phone.

## Data stored on your phone

TapNap saves only your settings (for example, tap speed, chosen actions and your list of excluded apps), plus a few counters and flags for its own status checks. These stay in the app's private storage on your phone and are deleted when you uninstall it.

If Android backup is on for your phone, Android may include these settings in your Google account backup so they're restored on a new phone. TapNap itself sends nothing anywhere.

If you install TapNap from Google Play, it may ask Google Play to show the standard "rate this app" prompt after you've used it a while. That prompt is shown by Google Play; TapNap doesn't send any data for it.

## Reporting a problem

The "Report a problem" button lets you either email the developer (parthparakhiya.dev@gmail.com) through your own email app, or open a public bug report on GitHub in your browser. Both are pre-filled with your phone model, Android version, TapNap version, home-screen app and two TapNap settings, so the problem can be reproduced. Nothing is sent unless you choose to send it, and you can edit or delete any of it first. Emails are used only to answer your report. GitHub reports are public, and GitHub's own privacy policy applies to them.

## Permissions

| Permission | Why |
|---|---|
| Accessibility Service | Detect home-screen and lock-screen taps, and lock the screen |
| Vibrate | Optional haptic tick when an action runs |
| Notifications | Optional alert if Android turns TapNap's service off |
| See launchable apps | List your apps in the optional status-bar exclusion picker |
| Run at startup | Keeps that alert's periodic check scheduled after a reboot |

TapNap does not request internet, location, contacts, storage, camera or microphone access. The flashlight action uses Android's torch API, which needs no camera permission.

## Children

TapNap is not directed at children and collects no data from anyone.

## Changes

If this policy changes, the updated version will be published at this same address, with a new date.

## Contact

For questions about this policy, email parthparakhiya.dev@gmail.com.
