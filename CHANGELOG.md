# Changelog

## 0.1.2

- `triggerEvent` now accepts an optional `mode` parameter (`SoftLinkEventsMode.TEST` or `SoftLinkEventsMode.LIVE`). Pass `SoftLinkEventsMode.TEST` to record a trigger as a QA/test action — excluded from live analytics and quota, capped at the last 100 most recent per event, and auto-deleted after 3 days. Omitting it (or passing `SoftLinkEventsMode.LIVE`) is unchanged from previous versions (recorded as live).

## 0.1.0
* Matches the Flutter SDK 0.1.0
* The Android `device_id` is now an app-generated UUID stored locally. It was the Android ID or AppSet ID, so existing installs get a new `device_id` once after updating
* `setUserData()` accepts a `userData` map: `firstName`, `lastName`, `city`, `state`, `zip`, `country`, `gender`, `dob` are SHA256 hashed; other keys are sent as-is. Phone numbers are normalised to digits only before hashing
* The SDK reads the advertising ID itself at every launch, and an empty or all-zero ID is never sent
* `app-open` and `fingerprint/update` now send the device model (model only), brand, OS version, locale, screen size and a device user agent
* `resolveToken` now sends the app API key (`X-API-Key`)
* The SDK remembers the token of the last opened link for the duration set for the app in the SoftLink portal and adds it to `triggerEvent()` when no `linkToken` is passed. This needs the matching SoftLink backend (`/api/sdk/config`); without it nothing is remembered
* `triggerEvent()` sends a `trigger_type` with every event: `inorganic`, `indirect-inorganic` or `organic`
* Added `trackConversion()`, `SoftLinkConversionMetadata` and `SoftLinkEventName`
* Fixed `triggerEvent()` sending `platform` only when metadata was passed
* Fixed query parameters not being URL-encoded, which cut the install referrer at `&`
* Link handling follows the Flutter SDK's initial-link and stream logic