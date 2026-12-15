package com.starport.defense.mr.data

import com.starport.defense.mr.domain.model.BattleResultSummary
import com.starport.defense.mr.domain.model.CoopRoomState
import com.starport.defense.mr.domain.model.LeaderboardEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Lightweight zero-dependency HTTP REST client matching docs/backend-protocol.md (`/api/v1`).
 * Cleanly reports latency & graceful offline errors when server is unreachable.
 */
class OnlineClient {

    data class PingResult(val online: Boolean, val rttMs: Int, val message: String)
    data class AuthResult(val ok: Boolean, val userId: String, val token: String, val message: String)
    data class SyncResult(val ok: Boolean, val saveVersion: Int, val rttMs: Int, val message: String)
    data class RoomResult(val ok: Boolean, val room: CoopRoomState?, val message: String)

    suspend fun healthCheck(baseUrl: String): PingResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        try {
            val res = request("GET", "${baseUrl.trimEnd('/')}/health", null, null, timeoutMs = 2400)
            val rtt = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
            if (res.first in 200..299) PingResult(true, rtt, "云端已同步")
            else PingResult(false, rtt, "HTTP ${res.first}")
        } catch (e: Throwable) {
            PingResult(false, 0, e.javaClass.simpleName)
        }
    }

    suspend fun guestAuth(baseUrl: String, nickname: String, deviceId: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().put("nickname", nickname).put("deviceId", deviceId)
            val (code, raw) = request("POST", "${baseUrl.trimEnd('/')}/api/v1/auth/guest", body.toString(), null)
            if (code in 200..299) {
                val jo = JSONObject(raw)
                AuthResult(true, jo.optString("userId", deviceId), jo.optString("token", ""), "已登录")
            } else {
                AuthResult(false, deviceId, "", "登录失败 ($code)")
            }
        } catch (e: Throwable) {
            AuthResult(false, deviceId, "", "离线模式：${e.message ?: e.javaClass.simpleName}")
        }
    }

    suspend fun pushSave(baseUrl: String, token: String, saveJson: JSONObject, saveVersion: Int): SyncResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        try {
            val body = JSONObject()
                .put("expectedVersion", saveVersion)
                .put("idempotencyKey", UUID.randomUUID().toString())
                .put("payload", saveJson)
            val (code, raw) = request("PUT", "${baseUrl.trimEnd('/')}/api/v1/save", body.toString(), token)
            val rtt = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
            if (code in 200..299) {
                val jo = JSONObject(raw)
                SyncResult(true, jo.optInt("saveVersion", saveVersion + 1), rtt, "✓ 云端已同步")
            } else {
                SyncResult(false, saveVersion, rtt, "存档同步冲突 ($code)")
            }
        } catch (_: Throwable) {
            SyncResult(false, saveVersion, 0, "▲ 离线缓存")
        }
    }

    suspend fun reportBattle(baseUrl: String, token: String, stageId: Int, power: Int, result: BattleResultSummary): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("idempotencyKey", UUID.randomUUID().toString())
                .put("stageId", stageId)
                .put("isCoop", result.isCoop)
                .put("victory", result.victory)
                .put("stars", result.stars)
                .put("hpPercent", result.hpPercent)
                .put("kills", result.kills)
                .put("durationSec", result.durationSec)
                .put("reachedWave", result.reachedWave)
                .put("power", power)
            val (code, raw) = request("POST", "${baseUrl.trimEnd('/')}/api/v1/battle/finish", body.toString(), token)
            code in 200..299 && JSONObject(raw).optBoolean("accepted", false)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun fetchLeaderboard(baseUrl: String, boardId: String, myNickname: String, myPower: Int): Pair<Boolean, List<LeaderboardEntry>> = withContext(Dispatchers.IO) {
        try {
            val (code, raw) = request("GET", "${baseUrl.trimEnd('/')}/api/v1/leaderboard/$boardId", null, null, timeoutMs = 2400)
            if (code in 200..299) {
                val arr = JSONObject(raw).optJSONArray("entries")
                if (arr != null && arr.length() > 0) {
                    val out = (0 until arr.length()).map { i ->
                        val e = arr.getJSONObject(i)
                        LeaderboardEntry(
                            rank = e.optInt("rank", i + 1),
                            nickname = e.optString("nickname", "先锋-${i + 1}"),
                            scoreLabel = e.optString("scoreLabel", "第 ${18 - i} 关"),
                            power = e.optInt("power", 80000 - i * 4000),
                            isMe = e.optString("nickname") == myNickname,
                        )
                    }
                    return@withContext true to out
                }
            }
        } catch (_: Throwable) {
        }
        false to fallbackLeaderboard(boardId, myNickname, myPower)
    }

    suspend fun createCoopRoom(baseUrl: String, token: String, nickname: String, power: Int, difficulty: Int): RoomResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().put("nickname", nickname).put("power", power).put("difficulty", difficulty)
            val (code, raw) = request("POST", "${baseUrl.trimEnd('/')}/api/v1/coop/rooms", body.toString(), token, timeoutMs = 2400)
            if (code in 200..299) {
                val r = JSONObject(raw).getJSONObject("room")
                return@withContext RoomResult(true, parseRoom(r, true), "房间已创建")
            }
        } catch (_: Throwable) {
        }
        // Offline local simulation room so user can still preview 2P dual-lane MR sandbox cleanly!
        val code = (100000..999999).random().toString()
        RoomResult(
            ok = true,
            room = CoopRoomState(code, difficulty, true, nickname, power, false, "星港援护AI·极霜", (power * 0.96f).toInt(), true, "离线演练房（连接后端可真人联机）"),
            message = "已创建本地演练房 $code",
        )
    }

    suspend fun joinCoopRoom(baseUrl: String, token: String, code: String, nickname: String, power: Int): RoomResult = withContext(Dispatchers.IO) {
        val clean = code.trim().uppercase()
        if (clean.length != 6 || !clean.all { it.isLetterOrDigit() }) {
            return@withContext RoomResult(false, null, "请输入 6 位有效房间码")
        }
        try {
            val body = JSONObject().put("nickname", nickname).put("power", power)
            val (httpCode, raw) = request("POST", "${baseUrl.trimEnd('/')}/api/v1/coop/rooms/$clean/join", body.toString(), token, timeoutMs = 2400)
            if (httpCode in 200..299) {
                val r = JSONObject(raw).getJSONObject("room")
                return@withContext RoomResult(true, parseRoom(r, false), "已加入房间 $clean")
            }
            val msg = runCatching { JSONObject(raw).optString("error", "房间不存在") }.getOrDefault("房间不存在")
            return@withContext RoomResult(false, null, msg)
        } catch (_: Throwable) {
            return@withContext RoomResult(false, null, "无法连接后端服务器，请检查地址或先创建演练房")
        }
    }

    private fun parseRoom(r: JSONObject, isHost: Boolean): CoopRoomState = CoopRoomState(
        roomCode = r.optString("code", "K7B901"),
        difficulty = r.optInt("difficulty", 10),
        isHost = isHost,
        hostName = r.optString("hostName", "房主"),
        hostPower = r.optInt("hostPower", 50000),
        hostReady = r.optBoolean("hostReady", false),
        guestName = r.optString("guestName", "等待队友加入…"),
        guestPower = r.optInt("guestPower", 0),
        guestReady = r.optBoolean("guestReady", false),
        statusText = r.optString("status", "等待双方就绪"),
    )

    private fun fallbackLeaderboard(boardId: String, myNickname: String, myPower: Int): List<LeaderboardEntry> {
        val unit = when (boardId) {
            "endless" -> { i: Int -> "第 ${92 - i * 5} 波" }
            "crisis" -> { i: Int -> "${(48.6 - i * 4.2).toString().take(4)}M 伤害" }
            "coop" -> { i: Int -> "救援 ${28 - i * 2} 阶" }
            else -> { i: Int -> "第 ${42 - i * 4} 关 ★★★" }
        }
        val names = listOf("银河铁骑·零", "赤焰执政官", "开普勒守望者", "极寒蕾拉控", "虚空猎手V7", "星港老兵阿铁")
        return names.mapIndexed { idx, n ->
            LeaderboardEntry(idx + 1, n, unit(idx), 168000 - idx * 18400, isMe = n == myNickname)
        } + LeaderboardEntry(42, myNickname, if (boardId == "endless") "第 24 波" else "第 6 关 ★★☆", myPower, isMe = true)
    }

    private fun request(method: String, urlStr: String, body: String?, token: String?, timeoutMs: Int = 3500): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use(BufferedReader::readText) }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }
}
