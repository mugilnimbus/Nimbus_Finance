# 0008. Venusta name and the glass design

| Field | Value |
|---|---|
| Status | Accepted. The repository name is changed by ADR 0009 |
| Version | Unreleased |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md:7 · commit 311e905 |

**Decision:** The app is named Venusta. Its look is frosted glass over a soft glow, with one glass dock for navigation and the assistant.

**Reason:** The owner asked for an AI-first, minimal design and a new name that starts with Venus. Plain "Venus" is close to existing finance and consumer brands, so the name is one distinct word.

| Rule | How it is applied |
|---|---|
| One name everywhere | App ID `com.venusta.app`, Kotlin packages, backup format, sync header, server, Docker and settings all use Venusta. Venusta installs as a new app; older `.nimbusbackup` files still restore |
| Names that stay | The separate Nimbus AI app and its repository; ADR 0009 sets both names |
| Blur without a library | Glass is drawn with Compose graphics layers on Android 12+, with a tinted fill on older phones. Haze was not used: it adds about 25 libraries |
| Money colours keep their meaning | Spending is plain text, income is green; the glow colour never marks money |
| Readable text | White text on every gradient keeps 4.5:1 contrast, checked by unit tests |
| Every gesture has a button | Swipes on the dock repeat what its buttons do |
| No microphone button | Android speech recognition can send audio off the phone |
