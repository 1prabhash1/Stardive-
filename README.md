# Stardive

**An AI agent for Android that sees your screen and operates your phone by voice or text.**

> **Status:** in early development. Features listed under the roadmap may not work yet.

## What it does

Tell Stardive what you want, by speaking or typing. It reads the screen, then taps and types to carry out the task.

## Roadmap

- [ ] Clean, iPhone-inspired interface
- [ ] Screen reading, tapping and typing
- [ ] Voice control with interruption
- [ ] Floating button and action log
- [ ] Scheduled tasks (time, delay, battery level, alarm or call), including offline triggers
- [ ] "Waiting" state with approval for tasks blocked while offline
- [ ] Notification monitoring and message replies
- [ ] Screen-share reports that wait for your approval

## Tech stack

- Kotlin and Jetpack Compose
- Gemini Live API (`models/gemini-4-live`)
- Android accessibility and screen capture APIs

## Getting started
Voice agent that listens, reads the screen via Android Accessibility, and taps, types, and swipes across apps with OpenRouter and Soniox.
### Requirements

- Android Studio (latest stable)
- An Android phone
- A Gemini API key with access to the Live model

### Setup

1. Clone the repository:

   ```bash
   git clone https://github.com/1prabhash1/stardive.git
   ```

2. Open the project in Android Studio.

3. Add your API key to `local.properties` (never commit this file):

   ```properties
   GEMINI_API_KEY=your_key_here
   ```

4. Build and run on your phone.

5. When prompted, grant the accessibility, microphone, screen capture, overlay and notification permissions.

## Usage

Try commands like:

- "Open Settings and turn on dark mode."
- "Write a message to Sam saying I'll be 10 minutes late."
- "When my battery drops to 20%, remind me to charge."

## Privacy and safety

Stardive can see and control your phone, so use it with care.

- Screen content and voice input may be sent to Google's Gemini API.
- Avoid using it on screens showing passwords, banking details or other private data.
- Review actions before allowing anything that sends, deletes or buys.
- Automating some apps, such as WhatsApp, may break their terms of service and risk your account.

## Known limitations

- Some screens and buttons cannot be tapped.
- Some websites do not respond to the agent.

## Contributing

Issues and pull requests are welcome. Please open an issue before starting a large change.

## License

Released under the MIT License. See [LICENSE](LICENSE).
