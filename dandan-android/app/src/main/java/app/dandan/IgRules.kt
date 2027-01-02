package app.dandan

/** 인스타 가림막의 판단 규칙. 화면 읽기와 떼어 놓아서 폰 없이 테스트할 수 있다. */
object IgRules {
    /** 스토리 줄이 맨 위에서 벗어났으면(또는 한동안 안 보이면) 피드가 올라온 것으로 본다. */
    fun scrolledAway(recent: Boolean, trayBottom: Int, trayRest: Int, topBar: Int): Boolean =
        recent && (trayBottom <= topBar + 20 || trayBottom < trayRest - 40)

    /** 홈 탭을 눌러도 되는지. 2.5초에 한 번, 10초에 세 번까지만. jumps는 지난 누름 시각 기록이고 오래된 것은 여기서 지운다. */
    fun canJump(now: Long, lastJump: Long, jumps: MutableList<Long>): Boolean {
        jumps.removeAll { now - it > 10_000L }
        return now - lastJump > 2500L && jumps.size < 3
    }
}
