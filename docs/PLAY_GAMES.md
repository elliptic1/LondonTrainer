# Play Games: cloud save, achievements and leaderboards

Signing in to Play Games is optional. It saves every opening's progress and the settings to the player's Play Games saved game, merges them across phones, unlocks achievements and submits two leaderboard scores. The phone's own storage comes first: everything works offline and signed out.

**The feature is off until the ids in [`games.xml`](../app/src/main/res/values/games.xml) are filled in.** With no project id there is no Settings section and the Play Games SDK is never started.

## How it works

| File | What it does |
| --- | --- |
| `SaveFile.kt` | What is saved, how two versions merge, and the JSON format. No Android or Google types. |
| `Sync.kt` | When and how to sync. Reaches Play Games through the small `Cloud` interface, so tests use a fake. |
| `PlayGames.kt` | The Play Games SDK behind `Cloud`, and the part that lives as long as the process. |
| `Achievements.kt` | The achievements, and what saved progress has earned. |
| `Quests.kt`, `Xp.kt` | Daily quests, milestones, XP and levels, worked out from saved progress. No Play Games code. |
| `Rewards.kt` | The level across openings, leaderboard scores, and the news shown when a session ends. |
| `Memory.kt`, `Storage.kt` | One opening's live progress, and how the phone stores it. |
| `PlayGamesSettings.kt` | The Settings section. |

There is one saved game, named `progress`. A sync opens it, merges it into the live progress on the main thread, and writes the result back if the phone knew something new. Syncs run one at a time; requests made meanwhile become one more. They happen on launch, on returning to the app, after each line, review, Branch Drill or Blitz run, on a settings change, on a reset, and on leaving the app with something unsaved. There is no retry timer: after a failure, the next of these tries again.

### Merging

| Data | Rule |
| --- | --- |
| Position cards | The greater of (lapses, box, due), in that order. A review only ever moves a card up this order. |
| Lines, XP and other lifetime counts (recalled moves, answers to Black's surprises, Branch Drills, Blitz moves) | Each phone counts its own under a random id, and the total is the sum. The id lives outside Android backup, so a restored phone gets a new one. After a reset a phone counts that opening under a new id, `<id>~<time of the reset>`, so if older progress comes back the new counts add to it instead of hiding behind it. Totals from versions before 2.3, and the XP credited for them, go under the shared id `legacy`. |
| Blitz best | The higher. |
| Badges (milestones and achievements) | Everything either has. Ids this version doesn't know are kept. |
| Days practiced and daily quests done | Every day either has, with the quests done on either. |
| Today's tallies for daily quests | By day, then phone: the higher of each count. The latest 3 days are kept, so phones in different timezones don't lose each other's day. A day more than one ahead (a wrong clock) is ignored, and removed from the save at the next sync. |
| Streak | Runs of days that overlap or touch join up. Otherwise the later run is current. |
| Reset | Each opening lists the phones whose learning may be in it, with the latest reset that covered each (`resets`). A reset covers every phone known at the time, whichever id it counts under by now. Any phone it covered, including the one it was made on, then starts a new counting id. One version replaces another only if a later reset covered every phone in the other. Otherwise both are kept, so a reset can't clear a phone it didn't know. |
| Settings (sound, teaching, board, Hard mode) | The latest change wins. The chosen opening and reminders stay on each phone. |

XP for quests and milestones isn't counted anywhere: it's worked out from what's marked done, so finishing one on two phones pays once.

Openings a build doesn't know are kept and written back. A save with a higher `format`, or one that can't be read, is never overwritten; Settings says so instead. Raise `SaveFormat` whenever an older build would lose or misread something.

On phones with separate histories, those old totals merge to the larger, not the sum: that is the price of never counting a restored backup twice.

### Resets and accounts

- The phone remembers the player it last synced with. If someone else is signed in, nothing syncs or unlocks until they press **Add this phone's progress to this profile** and confirm.
- On that move, and on a phone's first sync, neither side's resets cover the other, so everything is combined. This holds in conflicts too. The exception is a phone restored from a backup: a reset that covered the original phone covers it as well. After that, resets apply as above.

## Play Console setup

Menu names come from Google's documentation ([setup](https://developer.android.com/games/pgs/console/setup), [features](https://developer.android.com/games/pgs/console/enable-features), [publishing](https://developer.android.com/games/pgs/console/publish)) as of December 2026. They may differ from what the console shows.

1. **Create the project.** Play Console → London Trainer → **Grow users → Play Games Services → Setup and management → Configuration**. Choose **Yes, my game already uses Google APIs**, pick the Cloud project `london-trainer-games` (project number 264199299810), and press **Use**. If the Play Games Services menu is missing, check that the app is set up as a game in its store settings.
2. **Enable the API.** In Google Cloud, with `london-trainer-games` selected, enable **Google Play Game Services** (`games.googleapis.com`):

   ```sh
   gcloud services enable --project london-trainer-games games.googleapis.com
   ```

3. **Configure the OAuth consent screen** for the same project. The scopes must include `games` and `games_lite`; neither needs verification. `drive.appdata` is not needed. Make it available to everyone (publish it), or add each tester.
4. **Create three Android credentials.** For each fingerprint, choose **Add credential → Android**, then **Create OAuth client**, with type Android and package `com.tbse.london`:

   | Build | Where its SHA-1 is |
   | --- | --- |
   | Installed from Play | Play Console → the app signing page → app signing key certificate |
   | Local release build | The same page → upload key certificate |
   | Debug build | `keytool -list -v -alias androiddebugkey -keystore ~/.android/debug.keystore -storepass android` |

   A build signed with a key that isn't listed can't sign in. This is the usual cause of a sign-in that closes at once.
5. **Turn on saved games.** Configuration → **Edit properties** → **Saved Games: ON** → **Save**. This can take up to 24 hours to work. Google says clearing the data of Google Play services on a test device makes it immediate.
6. **Create the achievements** under **Setup and management → Achievements**, from the table below. All are standard (not incremental) and revealed. Then create the two leaderboards.
7. **Add testers** under **Setup and management → Testers**. Until the configuration is published only they can sign in.
8. **Paste the ids into `games.xml`.** `game_services_project_id` is the number shown on the Configuration page. Each achievement's and leaderboard's id looks like `CgkI...`. One left blank is skipped. These ids aren't secret.
9. **Test** with the checklist below.
10. **Publish** under **Setup and management → Publishing**. Google asks for this at least 2 hours before releasing the build that uses it. The remaining properties (description, category, graphics) are required by then.

### Achievements

The icons are in `design/achievements/`, made by `tools/gen_achievement_icons.py`. Points total 1000, the most Play Console allows. The iPhone app has the same list, so change both or neither.

| String in `games.xml` | Title | Description | Points | Icon |
| --- | --- | --- | --- | --- |
| `achievement_first_line` | First London | Finish your first line. | 25 | `first_line.png` |
| `achievement_full_setup` | The Whole Setup | Get all eight setup moves on the board in one line. | 50 | `full_setup.png` |
| `achievement_clean_line` | By Heart | Finish a line with no hints or mistakes. | 50 | `clean_line.png` |
| `achievement_hard_line` | No Training Wheels | Finish a line in Hard mode with no mistakes. | 75 | `hard_line.png` |
| `achievement_clean_branch` | No Surprises | Finish a Branch Drill with no hints or mistakes. | 75 | `clean_branch.png` |
| `achievement_adjust_50` | Flexible | Answer 50 of Black’s surprises from memory. | 75 | `adjust_50.png` |
| `achievement_recall_50` | Fifty Positions | Know 50 positions from memory. | 75 | `recall_50.png` |
| `achievement_long_term_25` | It Sticks | Make 25 positions long-term. | 100 | `long_term_25.png` |
| `achievement_comeback` | Lesson Learned | Turn a position you once got wrong into a long-term one. | 75 | `comeback.png` |
| `achievement_ready_50` | Halfway Ready | Reach 50% London readiness. | 100 | `ready_50.png` |
| `achievement_blitz_10` | Quick Thinking | Survive 10 moves in Blitz Survival. | 50 | `blitz_10.png` |
| `achievement_blitz_30` | Second Nature | Survive 30 moves in Blitz Survival. | 100 | `blitz_30.png` |
| `achievement_streak_7` | A Week of London | Practice seven days in a row. | 50 | `streak_7.png` |
| `achievement_streak_30` | Habit Formed | Practice 30 days in a row. | 100 | `streak_30.png` |

They are worked out from London's saved progress, so what was learned before signing in counts. The exceptions describe a single run and have to be earned from 2.3 on: `full_setup`, `hard_line` and `clean_branch`.

### Leaderboards

Create both under **Setup and management → Leaderboards**.

| String in `games.xml` | Name | Score format | Ordering | Limits | Icon |
| --- | --- | --- | --- | --- | --- |
| `leaderboard_blitz_best` | Blitz Survival Best Streak | Integer, no decimals | Larger is better | Lower limit 1 | `blitz_30.png` (optional) |
| `leaderboard_total_xp` | Total XP | Integer, no decimals | Larger is better | Lower limit 1 | `ready_50.png` (optional) |

Scores are London's only, so openings still being written never count. They're submitted after a sync or a finished session, when signed in as the player the progress belongs to, and only if they've gone up since the app started. Scores come from the phone and could be faked; turn on leaderboard tamper protection if Play Console offers it.

### Every string in `games.xml`

`game_services_project_id` (digits only), `achievement_first_line`, `achievement_full_setup`, `achievement_clean_line`, `achievement_hard_line`, `achievement_clean_branch`, `achievement_adjust_50`, `achievement_recall_50`, `achievement_long_term_25`, `achievement_comeback`, `achievement_ready_50`, `achievement_blitz_10`, `achievement_blitz_30`, `achievement_streak_7`, `achievement_streak_30`, `leaderboard_blitz_best`, `leaderboard_total_xp`.

A project id that is blank or a placeholder keeps Play Games off. A blank or placeholder achievement or leaderboard id is skipped, and **View leaderboards** is hidden until at least one leaderboard has an id.

## Manual test checklist

Unit tests cover merging and the sync engine against a fake. None of this has been run against real Play Games: do it before release, with a tester account and a build whose signing key is registered.

- [ ] **Blank ids:** no PLAY GAMES section, nothing about Play Games in logcat, and everything else works.
- [ ] **Signed out:** no prompt on launch. The section offers sign-in, and cancelling it leaves the app usable.
- [ ] **Signing in** on a phone with progress: Settings shows the player and "Progress saved", and achievements already earned unlock.
- [ ] **Fresh phone:** install, sign in, and progress, streak, line totals and settings appear without a restart.
- [ ] **Two phones:** practice different lines on both, bring each to the front twice, and both show the same totals.
- [ ] **Conflict:** practice on both in airplane mode, reconnect both, and nothing is lost.
- [ ] **Reset:** reset an opening on one phone. The other loses that opening's progress at its next sync and keeps the rest.
- [ ] **Offline:** finish a line in airplane mode, reopen online, and it's saved.
- [ ] **Mid-line:** start a line on one phone as another's progress arrives. The line carries on.
- [ ] **Leaving at once:** finish a line and go straight to the home screen. The other phone gets it.
- [ ] **Account switch:** change the Play Games account. Settings explains, nothing syncs or unlocks, and adding the progress after confirming combines both.
- [ ] **XP and quests:** finish the same daily quest on two phones, sync both, and it's paid once. The level matches on both.
- [ ] **Blitz on two phones:** both show the higher best after a sync, and reviews are unchanged.
- [ ] **Quiet catch-up:** progress arriving from another phone, and the first launch after an upgrade, show no banner.
- [ ] **Leaving Blitz:** go back in the middle of a run. Its XP and quest moves are kept, and any news shows on the home screen.
- [ ] **Leaderboards:** after a Blitz best, both boards show London's figures. A lower run, and one while signed out, change nothing. **View leaderboards** opens the list.
- [ ] **View achievements** opens the list, and back returns to Settings.
- [ ] **Release build from Play:** all of the above signs in with the Play app-signing key.

## Privacy policy and Data safety

Both must be updated **before** a build with ids reaches users. The policy is on the `gh-pages` branch. Its published text still says the app has no analytics and no internet access, which stopped being true when Google Analytics for Firebase was added; fix that at the same time.

Proposed wording for Play Games:

> **Play Games (optional)**
>
> You can use London Trainer without an account. If you have a Google Play Games profile, Play Games signs you in automatically when the app starts, and the app saves your training progress and settings to your Play Games profile so that they can be restored and shared between your phones, and it unlocks achievements and submits leaderboard scores there. The saved data is: the positions you've practiced and when they're next due, the days you practiced, your streaks and line counts, your XP, quests and achievements, counts of what you did on the last few days, your best Blitz Survival streak, when you last reset an opening, your sound, teaching, board and Hard mode settings, and a random id for each phone, used to add up counts and to work out which phones a reset applies to. The app reads your Play Games player id and name. It shows the name in Settings, and keeps the id on your phone so that it doesn't mix two people's progress.
>
> Google stores this data under [its privacy policy](https://policies.google.com/privacy). Depending on your Play Games profile settings, other people may be able to see your achievements and your leaderboard scores (best Blitz Survival streak and total XP) next to your Play Games name. We don't receive this data on servers of our own. Resetting an opening in the app also clears that opening from your saved game. To delete all of it, delete London Trainer's data in your Play Games profile settings.

Proposed Data safety changes, to be checked against Google's current definitions and its [Play Games Services disclosure guidance](https://developer.android.com/games/pgs/data-collection):

- **Personal info → User IDs:** collected, optional, for app functionality and account management (the Play Games player id).
- **App activity → Other user-generated content or Other actions:** collected, optional, for app functionality (training progress, XP, quests, achievements and leaderboard scores).
- **Encrypted in transit:** yes. **Users can request deletion:** yes, through their Play Games profile.
- **The SDK itself:** Google says it automatically collects gamer identity (name, avatar) and its own analytics and diagnostics. Diagnostics may apply even to players who don't sign in, since the SDK starts with the app.
- Keep the existing analytics answers.
