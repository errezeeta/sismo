<img src="docs/icon.svg" width="96" align="right" alt="Sismo's icon: a heartbeat in ink on red graph paper">

# Sismo

A seismograph, pointed inwards. It takes what a Fitbit Air measures and writes it on a strip of paper you pull along with your finger.

![Four screens of Sismo: day, night, week and trends](docs/sismo.png)

It all starts with the strip. This is one whole day:

![A day on one strip: sleep, heart rate and steps, from midnight to midnight](docs/day.png)

**03:12** &nbsp; The quietest moment of the day: 44 beats per minute. You were there, but you missed it.

**07:38** &nbsp; Awake. The blocks end and the needle jumps.

**08:07** &nbsp; The busiest walk of the day. Every green bar is steps.

**11:40** &nbsp; A hole in the line. The band was off, so Sismo draws nothing. Missing data is a gap, never a zero.

**19:12** &nbsp; Weights. The ink turns red when your heart rate climbs. Hit your step goal and a rubber stamp lands on the exact minute, which is as close to confetti as this app gets.

**23:00** &nbsp; Turn the paper over.

![A night drawn as terrain: valleys of deep sleep, peaks of being awake, heart rate below](docs/night.png)

Nights are terrain. Valleys are deep sleep, summits are the times you woke up, and the thin line underneath is your heart.

Do that seven times and you get a week, one line per day, like the drums in an observatory:

![Seven days, one line each](docs/week.png)

Along with it comes a single suggestion. Not nine. One.

## House rules

Every number is compared with **your own** last 30 days, not with the average human, whom nobody has met.

You can scribble notes on the strip (coffee, alcohol, stress) and Sismo looks for what your best nights have in common. It calls them coincidences, because that's what they are. When the difference isn't clear it says nothing, and a test feeds it pure noise to make sure it keeps its mouth shut.

It isn't a medical device. If something worries you, see a doctor, not a README.

There's also a widget, workout sheets, trends over 7, 30 and 90 days, tracing one day over another, and pictures to share. Reminders are off until you ask for them.

## Can I use it?

You can [download the APK](../../releases/latest) (Android 10+), but it will politely refuse to let you in: the server accepts exactly one Google account, and it's mine. To use it with your own band you'd need to run your own server. The app itself speaks Spanish.

The person in these pictures is made up.

## Under the paper

```
Fitbit Air → Fitbit app → Google Health API → server (Cloud Run) → Sismo
```

`app/` is Kotlin and Jetpack Compose, with every chart drawn by hand on a canvas. `server/` is Python and FastAPI.

The Google grant never leaves the server (Secret Manager). The app gets its own session, renewed as you use it, and keeps what it has read encrypted on the phone, so it opens instantly and works offline.

When something breaks, it says what:

| Code | What happened | What the app does |
|---|---|---|
| 401 | the session has ended | asks you to connect |
| 409 `google_expired` | Google expired the grant | asks you to connect; saved data stays |
| 409 `google_permission` | a box was left unticked when granting access | asks you to connect |
| 502 `google_unavailable` | Google isn't answering | offers to retry |

If the Google Cloud project is in "testing", Google expires the grant every 7 days. Publishing the app on the OAuth consent screen avoids it.

### Working on it

```sh
./gradlew testDebugUnitTest                           # app
SISMO_SHOTS=/tmp/shots ./gradlew testDebugUnitTest    # same, and saves every screen
python -m unittest discover -s server/tests           # server
```

Pushing an annotated tag (`git tag -a vX.Y.Z`) publishes the signed APK, and the app offers the update by itself. The server is deployed by hand with the *Deploy server* workflow. Google Cloud permissions are tied to this repository's `main` branch.

---

Set in Bricolage Grotesque and Martian Mono, both under the OFL (`licenses/`). Unofficial: not affiliated with Fitbit or Google.
