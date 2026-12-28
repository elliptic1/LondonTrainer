package app.londontrainer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed interface Reward {
    class LevelUp(val level: Int) : Reward

    /** `kind`: "daily" or "milestone". */
    class QuestDone(val id: String, val kind: String, val title: String) : Reward

    class Unlocked(val achievement: Achievement) : Reward
}

class Banner(val title: String, val text: String)

/** Highest score wins on both. */
enum class Leaderboard(val id: String) { BlitzBest("blitz_best"), TotalXp("total_xp") }

/** What the leaderboards show others: London's only, so an opening still being written never counts. */
fun leaderboardScores(london: Progress): Map<Leaderboard, Long> =
    mapOf(Leaderboard.BlitzBest to london.blitzBest.toLong(), Leaderboard.TotalXp to totalXp(london))

/**
 * XP, quests and achievements. Each opening's [Progress] holds the facts; this adds them up and notices what was earned
 * just now. News is held back until a session ends, and only things done on this phone make any.
 * `memories` are the openings on offer, and `trees` those loaded.
 */
class Rewards(
    private val memories: Map<String, Memory>,
    private val trees: () -> Map<String, Repertoire>,
    private val report: (Reward) -> Unit = {},
) {
    private val news = mutableListOf<Reward>()
    private var playing = false

    /** XP earned on this phone since [begin]. */
    var gained by mutableLongStateOf(0L)
        private set
    var banner by mutableStateOf<Banner?>(null)
        private set

    /** The level counts every opening. */
    val xp get() = memories.values.sumOf { totalXp(it.progress) }

    init {
        for ((id, memory) in memories) memory.listener = { before, after -> learned(id, before, after) }
    }

    private fun learned(id: String, before: Progress, after: Progress) {
        val new = xp
        val old = new - totalXp(after) + totalXp(before)
        gained += new - old
        val found = buildList {
            for ((day, mask) in after.days) if (mask != before.days[day]) dailyQuests(day).forEachIndexed { slot, quest ->
                if (after.questDone(day, slot) && !before.questDone(day, slot)) add(Reward.QuestDone(quest.id, "daily", quest.title))
            }
            val fresh = after.badges - before.badges
            Milestones.filter { it.id in fresh }.forEach { add(Reward.QuestDone(it.id, "milestone", it.title)) }
            if (id == LondonId) Achievement.entries.filter { it.badge in fresh }.forEach { add(Reward.Unlocked(it)) }
            if (levelAt(new) > levelAt(old)) add(Reward.LevelUp(levelAt(new)))
        }
        news += found
        found.forEach(report)
    }

    /** Whatever was already earned, before there were badges or on another phone, is added without a fuss. */
    fun catchUp() {
        for ((id, rep) in trees()) memories[id]?.settle(rep, quietly = true)
    }

    /** Progress from elsewhere is about to come in. What this session has earned by itself is news, so it's worked out first. */
    fun beforeMerge() {
        if (playing) for ((id, rep) in trees()) memories[id]?.settle(rep, quietly = false)
    }

    /** A session is starting. */
    fun begin() {
        playing = true
        gained = 0
        banner = null
    }

    /** A session is over, finished or not: works out what needed the tree and shows the news. True if there is some. */
    fun finish(opening: String): Boolean {
        playing = false
        trees()[opening]?.let { memories[opening]?.settle(it, quietly = false) }
        if (news.isEmpty()) return false
        banner = bannerFor(news)
        news.clear()
        return true
    }

    fun dismiss() {
        banner = null
    }
}

/** One banner for everything that happened, the biggest first. */
fun bannerFor(news: List<Reward>): Banner {
    val level = news.filterIsInstance<Reward.LevelUp>().maxByOrNull { it.level }
    val lines = listOfNotNull(level?.let { "Level ${it.level}: ${rankName(it.level)}" }) +
        news.filterIsInstance<Reward.Unlocked>().map { "Achievement: ${it.achievement.title}" } +
        news.filterIsInstance<Reward.QuestDone>().map { "${if (it.kind == "daily") "Daily quest" else "Milestone"} done: ${it.title}" }
    val rest = lines.drop(1)
    return Banner(lines.first(), (if (rest.size > 3) rest.take(2) + "and ${rest.size - 2} more" else rest).joinToString("\n"))
}
