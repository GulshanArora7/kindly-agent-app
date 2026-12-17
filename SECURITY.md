# Security policy

Kindly can read the screen and act inside the apps its owner allows, so problems here matter.
How it is designed to stay safe is described in [docs/security-design.md](docs/security-design.md).

## Supported versions

Kindly has no numbered releases yet. Fixes are made on the `main` branch, so please check that a
problem still happens there before reporting it.

## Reporting a vulnerability

Please do not open a public issue for something that could be used against people's phones.
Report it privately instead: on this repository open the **Security** tab and choose
**Report a vulnerability**.

Include:

- what you did, step by step,
- what happened, and what you expected,
- the phone, the Android version, and the model provider you used.

This is a small project maintained in spare time. Reports are read and answered as soon as
that allows, and you will be credited in the fix unless you prefer not to be.

## What is worth reporting

- A way to make Kindly read or act in an app that is not on the allowed list.
- A step that should have asked first (sending, paying, deleting, calling) and did not.
- Text on a screen or in a message that makes Kindly follow instructions its owner did not give.
- A card number, one-time code or password reaching the model, the activity history or a log.
- A way round the settings lock.

## Out of scope

The model provider, the speech services and Android itself. The known limits are listed at the
end of [docs/security-design.md](docs/security-design.md).
