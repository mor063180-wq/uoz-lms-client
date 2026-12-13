# lms-client

Lightweight Persian Android client for the University of Zabol LMS
(Railine, https://lms.uoz.ac.ir) with Adobe Connect classes opened
inside the app instead of the official Adobe app.

Version 0.3.0: native dark forest-green/gold shell with five sections
(home, lessons, class, notifications, settings), bottom navigation,
personalization (accent color, home layout, font size) and the
student's weekly timetable driving the next-class card. Course
content, grades, files and the live class open in the in-app WebView
on Railine's own pages.

Privacy: sign-in happens on Railine's own page (the app never sees the
password), session cookies stay in the WebView's private storage, no
analytics, no intermediary server, no URL logging (class join links
carry a session value), backups disabled. The display name is stored
only in on-device preferences.

Build: GitHub Actions (`.github/workflows/build.yml` thin wrapper +
`ci/build.sh`), or locally with Gradle 8.9: `gradle assembleDebug`
(JDK 17, Android SDK 35).
