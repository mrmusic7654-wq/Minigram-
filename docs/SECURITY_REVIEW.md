# Safety review and remaining limitations

SkyDive can read screen contents and operate other apps. Use it only with a provider
and endpoint you trust. Screen text, screenshots, conversation history, and audio (when
cloud speech is selected) can leave the device. Screenshots are not redacted; do not
use screenshot modes on sensitive screens. Password-field text in the accessibility
tree is redacted, but apps may expose sensitive information in ordinary fields, labels,
notifications or images. This is not a substitute for reviewing what is on screen.

Action references are checked against the original captured tree, the currently visible
window packages, label and position. This is a best-effort heuristic, not proof of
identity: identical controls and in-app navigation can still be ambiguous. Coordinate
and gesture actions cannot be validated against an element. A failed action now stops
its remaining batch, but actions already performed cannot be rolled back.

Approval prompts are disabled by default, including for existing installations on the
first run after this change. The agent can send messages, delete data, or make purchases
without pausing. You can explicitly turn **Always** approval back on in Settings; it asks
before each action except wait and done. Risky-only relies on the model to flag
consequential taps and cannot reliably identify send, delete, purchase, or security
changes. Approval is not a security boundary: labels and coordinates can be ambiguous,
and screen text can contain prompt injection. Stop immediately if behavior is unexpected.

Provider keys no longer carry over to a new provider. If you previously switched
providers, inspect stored keys and rotate any key that may have been sent to the wrong
endpoint. Model endpoints require HTTPS, except keyless custom HTTP servers; HTTP still
exposes all prompts and screen data. Redirects are disabled. Gemini keys use a header
instead of the URL. Keystore failure still falls back to unencrypted private app
preferences; do not store keys on devices where that fallback is unacceptable.

Release builds are unsigned unless configured with a private signing key. Remaining
follow-up includes device-level tests for accessibility window transitions, gesture
cancellation, password fields and foreground-service behavior. Screenshots and ordinary
screen text cannot be reliably redacted automatically.
