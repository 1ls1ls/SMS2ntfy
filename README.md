# SMS2ntfy

Forward new Android SMS messages to [ntfy.sh](https://ntfy.sh/) using a topic ID for each SIM. Runs on Android 5.0 and newer.

**[Download the latest signed APK](https://github.com/1ls1ls/SMS2ntfy/releases/latest/download/SMS2ntfy.apk)** · [Releases](https://github.com/1ls1ls/SMS2ntfy/releases) · [Privacy](PRIVACY_POLICY.md)

## Setup

1. Install `SMS2ntfy.apk` on the phone that receives SMS. This is a separate app from the original forwarder. Turn off the old app if you no longer want it to forward messages.
2. On the receiving device, subscribe to a long, random topic in the ntfy app or at [ntfy.sh](https://ntfy.sh/). Use a different ID for each SIM if you want separate destinations.
3. Enter just the IDs in **SIM 1** and **SIM 2**. A blank field skips that SIM. Enter the same ID twice to share a topic. Use **Test** beside each entry to check that the correct subscriber receives a sample notification.
4. Tap **Save topics**, switch on **Forward incoming SMS**, and allow SMS access. Send a harmless SMS to each number to verify the mapping. **Include carrier name** is optional and requests phone access.

**Treat topic IDs like passwords.** Anyone who knows a public topic can subscribe or publish to it. The ntfy server can read and cache messages, including sign-in codes. See [ntfy topic guidance](https://docs.ntfy.sh/publish/#picking-a-topic) and the [privacy policy](PRIVACY_POLICY.md).

<img src="docs/images/setup.png" width="300" alt="SMS2ntfy setup with SIM 1 and SIM 2 topic fields, test buttons and forwarding switch">

## Routing and delivery

- Topics follow the Android SIM slots, so check the mapping after moving a SIM or changing an eSIM profile. The app uses the slot or subscription information supplied by Android. If the SIM is unknown, it only sends when both fields contain the same ID. Otherwise it shows a skipped-message status.
- Messages include the sender, SIM label, time and text. Long SMS segments are joined and [oversized notifications](https://docs.ntfy.sh/publish/#limitations) are split at UTF-8 character boundaries.
- Each SIM has an independent persistent queue. WorkManager retries connectivity failures, timeouts, rate limits and server errors with increasing delays. A server rejection leaves that message queued. Check the topic, then tap **Retry**. Delivery means the server accepted a notification. A lost acknowledgement can cause a duplicate.
- Tap **Pending notifications** to see the oldest 50 entries. Changing a topic asks before deleting its queued messages. Existing messages never switch destinations. A request already sent may still arrive.
- Switching forwarding off ignores new SMS and pauses queued work. Turning it on resumes delivery. **Reset app** clears local settings and pending messages. After an Android force-stop, reopen the app to resume.

## Build

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` or configure the SDK in Android Studio.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
# With an emulator or test device connected
./gradlew connectedDebugAndroidTest
```

The debug APK is in `app/build/outputs/apk/debug/`. Use a test device for instrumented tests.

## GitHub releases

[GitHub Actions](https://github.com/1ls1ls/SMS2ntfy/actions/workflows/apk.yml) runs the unit tests and Android lint on each push to `main` or manual run on `main`. It builds an optimized APK, signs and verifies it, then uploads one `SMS2ntfy.apk` to a new release. The workflow run number increases the Android version code.

For your own fork, configure the repository secrets `SMS2NTFY_KEYSTORE_BASE64` (a base64-encoded keystore with one signing key) and `SMS2NTFY_KEYSTORE_PASSWORD` (the same password for the store and key). Back up the key and password securely. Android updates require the same signing identity.

Based on [Tiger-Workshop’s SMS2Telegram](https://github.com/imTigger/SMS2Telegram). [MIT license](LICENSE.md).
