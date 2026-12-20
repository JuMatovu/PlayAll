package com.example.data.football

import org.json.JSONArray
import org.json.JSONObject

data class MatchTimelineEvent(
    val minute: String,
    val type: String, // GOAL, YELLOW_CARD, RED_CARD, SUBSTITUTION, VAR
    val teamSide: String, // HOME or AWAY
    val playerName: String,
    val detail: String? = null
)

data class MatchLineupPlayer(
    val name: String,
    val jersey: String?,
    val position: String?,
    val isStarter: Boolean
)

data class MatchLineupSide(
    val teamName: String,
    val formation: String?,
    val players: List<MatchLineupPlayer>
)

data class MatchDetailPayload(
    val events: List<MatchTimelineEvent>,
    val homeLineup: MatchLineupSide?,
    val awayLineup: MatchLineupSide?,
    val broadcasters: List<String>,
    val venue: String?
)

object MatchDetailParser {

    fun fromEspnSummaryJson(rawJson: String): MatchDetailPayload? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val headerComp = root.optJSONObject("header")
            ?.optJSONArray("competitions")?.optJSONObject(0)

        var homeId = ""
        var awayId = ""
        var homeName = "Home"
        var awayName = "Away"
        val headerCompetitors = headerComp?.optJSONArray("competitors")
        if (headerCompetitors != null) {
            for (i in 0 until headerCompetitors.length()) {
                val c = headerCompetitors.optJSONObject(i) ?: continue
                val t = c.optJSONObject("team")
                val id = c.optString("id").ifBlank { t?.optString("id").orEmpty() }
                val nm = t?.optString("displayName").orEmpty().ifBlank { t?.optString("name").orEmpty() }
                if (c.optString("homeAway") == "home") {
                    homeId = id
                    if (nm.isNotBlank()) homeName = nm
                } else {
                    awayId = id
                    if (nm.isNotBlank()) awayName = nm
                }
            }
        }

        // Broadcasters attribution from ESPN broadcasts / header broadcasts
        val broadcasters = LinkedHashSet<String>()
        fun collectBroadcasts(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                val mediaName = b.optJSONObject("media")?.optString("shortName")
                    ?.ifBlank { b.optJSONObject("media")?.optString("name") }
                    ?: b.optString("names")
                if (!mediaName.isNullOrBlank()) broadcasters.add(mediaName.trim())
                val namesArr = b.optJSONArray("names")
                if (namesArr != null) {
                    for (j in 0 until namesArr.length()) {
                        val n = namesArr.optString(j).trim()
                        if (n.isNotBlank()) broadcasters.add(n)
                    }
                }
            }
        }
        collectBroadcasts(headerComp?.optJSONArray("broadcasts"))
        collectBroadcasts(root.optJSONArray("broadcasts"))

        val venue = root.optJSONObject("gameInfo")?.optJSONObject("venue")?.optString("fullName")
            ?.takeIf { it.isNotBlank() }

        // Key events (goals, cards, subs)
        val eventsOut = ArrayList<MatchTimelineEvent>()
        val keyEvents = root.optJSONArray("keyEvents")
        if (keyEvents != null) {
            for (i in 0 until keyEvents.length()) {
                val ev = keyEvents.optJSONObject(i) ?: continue
                val text = ev.optString("text").trim()
                val shortText = ev.optString("shortText").trim()
                val clock = ev.optJSONObject("clock")?.optString("displayValue")?.trim().orEmpty()
                val typeText = ev.optJSONObject("type")?.optString("text")?.lowercase().orEmpty()
                val teamId = ev.optJSONObject("team")?.optString("id").orEmpty()
                val side = when {
                    teamId.isNotBlank() && teamId == homeId -> "HOME"
                    teamId.isNotBlank() && teamId == awayId -> "AWAY"
                    else -> "HOME"
                }
                val kind = when {
                    typeText.contains("goal") || text.contains("Goal!", true) -> "GOAL"
                    typeText.contains("yellow") -> "YELLOW_CARD"
                    typeText.contains("red") -> "RED_CARD"
                    typeText.contains("sub") -> "SUBSTITUTION"
                    typeText.contains("var") -> "VAR"
                    else -> continue
                }
                val participants = ev.optJSONArray("participants")
                val athleteName = participants?.optJSONObject(0)
                    ?.optJSONObject("athlete")?.optString("displayName")
                    ?.takeIf { it.isNotBlank() }
                    ?: shortText.ifBlank { text.take(40) }
                eventsOut.add(
                    MatchTimelineEvent(
                        minute = clock.ifBlank { "•" },
                        type = kind,
                        teamSide = side,
                        playerName = athleteName,
                        detail = shortText.takeIf { it.isNotBlank() && it != athleteName } ?: text.take(80)
                    )
                )
            }
        }

        // Lineups (rosters)
        var homeLineup: MatchLineupSide? = null
        var awayLineup: MatchLineupSide? = null
        val rosters = root.optJSONArray("rosters")
        if (rosters != null) {
            for (rIdx in 0 until rosters.length()) {
                val r = rosters.optJSONObject(rIdx) ?: continue
                val isHome = r.optString("homeAway") == "home" || r.optJSONObject("team")?.optString("id") == homeId
                val teamTitle = r.optJSONObject("team")?.optString("displayName")
                    ?.takeIf { it.isNotBlank() } ?: if (isHome) homeName else awayName
                val formation = r.optString("formation").takeIf { it.isNotBlank() }
                val rosterArr = r.optJSONArray("roster") ?: JSONArray()
                val players = ArrayList<MatchLineupPlayer>()
                for (pIdx in 0 until rosterArr.length()) {
                    val p = rosterArr.optJSONObject(pIdx) ?: continue
                    val athlete = p.optJSONObject("athlete") ?: continue
                    val pName = athlete.optString("displayName").ifBlank { athlete.optString("shortName") }
                    if (pName.isBlank()) continue
                    val jersey = p.optString("jersey").takeIf { it.isNotBlank() }
                    val pos = p.optJSONObject("position")?.optString("abbreviation")?.takeIf { it.isNotBlank() }
                    val starter = p.optBoolean("starter", pIdx < 11)
                    players.add(MatchLineupPlayer(pName, jersey, pos, starter))
                }
                val side = MatchLineupSide(teamTitle, formation, players)
                if (isHome && homeLineup == null) homeLineup = side else if (!isHome && awayLineup == null) awayLineup = side
            }
        }

        return MatchDetailPayload(
            events = eventsOut,
            homeLineup = homeLineup,
            awayLineup = awayLineup,
            broadcasters = broadcasters.toList(),
            venue = venue
        )
    }

    fun toStoredJson(payload: MatchDetailPayload): String {
        val obj = JSONObject()
        val evArr = JSONArray()
        payload.events.forEach { e ->
            evArr.put(
                JSONObject().apply {
                    put("minute", e.minute)
                    put("type", e.type)
                    put("teamSide", e.teamSide)
                    put("playerName", e.playerName)
                    if (e.detail != null) put("detail", e.detail)
                }
            )
        }
        obj.put("events", evArr)
        payload.homeLineup?.let { obj.put("homeLineup", lineupToJson(it)) }
        payload.awayLineup?.let { obj.put("awayLineup", lineupToJson(it)) }
        obj.put("broadcasters", JSONArray(payload.broadcasters))
        if (payload.venue != null) obj.put("venue", payload.venue)
        return obj.toString()
    }

    fun fromStoredJson(raw: String?): MatchDetailPayload? {
        if (raw.isNullOrBlank()) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val evArr = obj.optJSONArray("events") ?: JSONArray()
        val events = ArrayList<MatchTimelineEvent>(evArr.length())
        for (i in 0 until evArr.length()) {
            val e = evArr.optJSONObject(i) ?: continue
            events.add(
                MatchTimelineEvent(
                    minute = e.optString("minute"),
                    type = e.optString("type"),
                    teamSide = e.optString("teamSide", "HOME"),
                    playerName = e.optString("playerName"),
                    detail = e.optString("detail").takeIf { it.isNotBlank() }
                )
            )
        }
        val bcArr = obj.optJSONArray("broadcasters") ?: JSONArray()
        val broadcasters = (0 until bcArr.length()).mapNotNull { bcArr.optString(it).takeIf { s -> s.isNotBlank() } }
        return MatchDetailPayload(
            events = events,
            homeLineup = obj.optJSONObject("homeLineup")?.let(::lineupFromJson),
            awayLineup = obj.optJSONObject("awayLineup")?.let(::lineupFromJson),
            broadcasters = broadcasters,
            venue = obj.optString("venue").takeIf { it.isNotBlank() }
        )
    }

    private fun lineupToJson(side: MatchLineupSide): JSONObject {
        val arr = JSONArray()
        side.players.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    if (p.jersey != null) put("jersey", p.jersey)
                    if (p.position != null) put("position", p.position)
                    put("starter", p.isStarter)
                }
            )
        }
        return JSONObject().apply {
            put("teamName", side.teamName)
            if (side.formation != null) put("formation", side.formation)
            put("players", arr)
        }
    }

    private fun lineupFromJson(obj: JSONObject): MatchLineupSide {
        val arr = obj.optJSONArray("players") ?: JSONArray()
        val players = ArrayList<MatchLineupPlayer>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            players.add(
                MatchLineupPlayer(
                    name = p.optString("name"),
                    jersey = p.optString("jersey").takeIf { it.isNotBlank() },
                    position = p.optString("position").takeIf { it.isNotBlank() },
                    isStarter = p.optBoolean("starter", true)
                )
            )
        }
        return MatchLineupSide(
            teamName = obj.optString("teamName"),
            formation = obj.optString("formation").takeIf { it.isNotBlank() },
            players = players
        )
    }
}
