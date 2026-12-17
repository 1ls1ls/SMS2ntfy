# SMS2ntfy privacy policy

## What leaves the device

When you enable forwarding and grant SMS access, SMS2ntfy sends new incoming SMS messages from your selected SIM slots to [ntfy.sh](https://ntfy.sh/) over HTTPS. The request includes the topic ID, sender, message text, time and SIM label. It includes the carrier name if you enable that option. The service also receives the connection IP address. The app does not query your SMS history or contacts.

**Test** sends a sample message to the topic currently in that field, even if forwarding is off. It does not include real SMS content. The setup guide opens GitHub in your browser.

## Who can read a notification

Topic-only publishing uses no account or access token. Anyone who learns a public topic ID can read or publish messages on it. Use a long random ID, keep it private, and only forward messages you have permission to share. SMS may include login codes, financial information and private conversations.

HTTPS protects the connection. The service can read and [cache](https://docs.ntfy.sh/publish/#message-caching) messages, and notifications may appear on subscribers’ lock screens. See the [ntfy privacy policy](https://docs.ntfy.sh/privacy/). The app has no developer-operated message server, ads or analytics.

## On-device storage and controls

The app keeps topic IDs, switches, the latest delivery status and pending notifications in a private Room database on the phone. The database has no additional app-level encryption. The app disables Android backup and excludes the database from cloud backup and device transfer.

- A pending entry stores its original topic and formatted message until ntfy accepts it or you discard it. Failed deliveries can remain queued indefinitely.
- Turn off **Forward incoming SMS** to ignore new messages and pause retries. Requests already in flight may still arrive.
- Changing a topic asks for confirmation before deleting its pending entries. **Reset app** deletes all local settings, status and queued messages. Clearing app data or uninstalling also removes local data. These actions cannot delete copies on ntfy or on subscriber devices.

## Permissions

- **Receive SMS** lets the app process new SMS broadcasts in the background.
- **Phone state** is optional. Android can use it to look up active subscriptions and carrier names.
- **Internet** allows publishing to ntfy.sh. Android WorkManager uses network state, wake locks and boot notifications to schedule pending deliveries.

The source and change history are available in the [SMS2ntfy repository](https://github.com/1ls1ls/SMS2ntfy). Keep real topic IDs, phone numbers and message text out of public reports.
