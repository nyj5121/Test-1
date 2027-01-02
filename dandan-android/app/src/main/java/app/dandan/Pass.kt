package app.dandan

import android.os.SystemClock

/**
 * 친구가 승인해 준 뒤 10분 동안 통과시키는 표. 폰 시계(벽시계)가 아니라 부팅 후 경과 시간으로 재서,
 * 시계를 뒤로 돌려도 10분이 늘지 않는다. 재부팅하면 경과 시간이 0부터 다시 시작하므로 통과는 끝난 것으로 본다.
 */
object Pass {
    const val DURATION_MS = 10 * 60_000L

    /** 순수 규칙. 남은 시간이 0보다 크고 10분 이하이며, 같은 부팅일 때만 유효하다. */
    fun valid(endE: Long, passBoot: Int, nowE: Long, curBoot: Int): Boolean {
        if (passBoot != curBoot) return false
        val remain = endE - nowE
        return remain in 1..DURATION_MS
    }

    fun grant(key: String) {
        Store.put(key, SystemClock.elapsedRealtime() + DURATION_MS)
        Store.put(key + "_boot", Engine.bootCount(Store.app))
    }

    fun active(key: String): Boolean =
        valid(Store.long(key), Store.int(key + "_boot", -2), SystemClock.elapsedRealtime(), Engine.bootCount(Store.app))
}
