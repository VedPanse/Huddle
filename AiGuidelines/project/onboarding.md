# Huddle profile setup

Huddle's first-run experience is local profile setup, followed by Nearby or a private canvas. There is no account, questionnaire, paywall, cloud request or analytics funnel.

Profile setup and Edit your profile use a dedicated full-screen black page. Preserve the stable saved identity, prefilled name/photo/Orbital color, name validation and existing save behavior. Choose Emerald, Lava, Amber, Rose, Glacier or Violet; an optional photo is prepared locally. Explain that this public profile is visible to nearby Huddle users. Saving a profile never admits someone to a canvas.

First-use setup requires a valid name before saving. Editing an existing profile supports Cancel, Escape and native Back without saving. The form scrolls on short screens and above the keyboard. `AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH` currently replays setup on launch with saved values; it must not erase identity or work.

Nearby/Bluetooth consent is lazy and lifecycle-aware. Constructing the adapter or rendering a preview must not start radios. Keep explicit allow/settings/retry handling. No shared Wi-Fi, hotspot, room code or address is required. Unsupported targets still offer a private canvas.

Use current screen state/events rather than restoring deleted starter onboarding screens. Detailed current behavior is in `MobileApp/CANVAS.md`; actual platform acceptance is recorded separately in `MobileApp/IOS_NEARBY.md` and `CONTEST_ACCEPTANCE.md`.
