package com.luolit.app.ui.web

import android.content.Context
import android.os.Build
import com.luolit.app.data.Exam
import com.luolit.app.data.GradeTerm
import com.luolit.app.data.Lesson
import com.luolit.app.data.ManualExam
import com.luolit.app.data.Stat
import com.luolit.app.data.TermCode
import com.luolit.app.data.Week
import com.luolit.app.ui.NameMode
import com.luolit.app.ui.OverviewSection
import com.luolit.app.ui.Route
import com.luolit.app.ui.UiState
import com.luolit.app.ui.UpdateState
import com.luolit.app.ui.nextClassDay
import com.luolit.app.ui.nextDayLabel
import com.luolit.app.ui.semesterProgress
import com.luolit.app.ui.upcomingExams as upcomingExamCountdowns
import com.luolit.app.ui.theme.MonetPalette
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime

/**
 * 把 [UiState] 压成 Web 界面要的那一份 JSON。
 *
 * ## 为什么手写而不是 `@Serializable` 一层壳
 *
 * 这个对象是**两个代码库之间的契约**，会随 Web 版一起演进，而且上面全是"算出来的"字段：
 * 今天第几周、下一节课、还剩多少分钟、某学期统计。直接序列化 Snapshot 等于把内部模型
 * 暴露给前端——下个月 Kotlin 侧改一个字段名，Web 白屏，而且没人知道是哪次改坏的。
 * 这里显式列字段，等于把契约钉在明面上：加字段要改这里，前端不会悄悄坏掉。
 *
 * 字段名一律 camelCase 且与 `web/src/lib/mock.js` 完全一致——
 * 浏览器预览与真机跑的是同一套模板，不同步就测不出真问题。
 */
object WebState {

    private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /**
     * 路由在 Web 侧的标识。
     *
     * 不用 `Route.name` 直接当 id：Kotlin 的枚举名是内部实现（`Week` 对应的是
     * 课表页），Web 的 id 是界面语言（`schedule`）。两边各自命名，靠这张表对齐，
     * 将来任何一边改名都不会把另一边带崩。
     */
    fun routeId(route: Route): String = when (route) {
        Route.Overview -> "overview"
        Route.Week -> "schedule"
        Route.Exam -> "exam"
        Route.Grades -> "grades"
        Route.Settings -> "settings"
    }

    /** [routeId] 的反向映射；认不出返回 null（旧版 JS 传来的名字）。 */
    fun routeOf(id: String): Route? = Route.entries.firstOrNull { routeId(it) == id }

    /**
     * 概览卡片的标识。同样不直接用枚举名：`ThisWeek` 是内部术语，Web 侧叫 `week`。
     * 名字会写进偏好的只有枚举名，这一层只是展示用的翻译。
     */
    fun sectionId(section: OverviewSection): String = when (section) {
        OverviewSection.Timeline -> "timeline"
        OverviewSection.Exams -> "exams"
        OverviewSection.Card -> "card"
        OverviewSection.Bath -> "bath"
        OverviewSection.Checkin -> "checkin"
        OverviewSection.Semester -> "semester"
        OverviewSection.ThisWeek -> "week"
        OverviewSection.Grades -> "grades"
    }

    fun sectionOf(id: String): OverviewSection? =
        OverviewSection.entries.firstOrNull { sectionId(it) == id }

    fun snapshot(
        state: UiState,
        version: String,
        loggedIn: Boolean,
        context: Context? = null,
        today: LocalDate = LocalDate.now(),
        nowMinute: Int = LocalTime.now().let { it.hour * 60 + it.minute },
    ): String {
        val data = state.snapshot?.data
        val todayStr = today.toString()
        val weeks = data?.weeks.orEmpty()
        // 「今天所在周」与「课表正在查看的周」严格分离：概览的今日课程、这一周缩略格
        // 永远锚定 todayWeek，课表翻周不会再把概览刷成“今天没课”。
        val todayWeek = weeks.firstOrNull { it.no == data?.currentWeek }
            ?: weeks.firstOrNull { w -> w.days.any { it.date == todayStr } }
            ?: weeks.firstOrNull()
        val clampedWeekIdx = if (weeks.isEmpty()) 0 else state.weekIndex.coerceIn(0, weeks.lastIndex)
        val browsedWeek = weeks.getOrNull(clampedWeekIdx) ?: todayWeek
        val todayLessons = todayWeek?.lessons?.filter { it.date == todayStr }?.sortedBy { it.startMinute } ?: emptyList()
        val upcoming = todayLessons.firstOrNull { it.startMinute > nowMinute }
        val exams = mergeExams(state)
        val upcomingExams = upcomingExamCountdowns(exams, today, nowMinute, Int.MAX_VALUE)
        val grades = data?.grades

        val stat = grades?.stat ?: Stat()
        val weekCount = todayWeek?.lessons?.size ?: 0
        // 学期进度：和原生 SemesterTimeline 用同一个算法，两套界面不能各算一份百分比
        val nextClass = nextClassDay(weeks, today, nowMinute)
        val semesterPercent = semesterProgress(
            weeks = weeks,
            currentNo = data?.currentWeek ?: 0,
            today = today,
        )?.percent ?: 0
        val palette = MonetPalette.resolve(
            context = context,
            dark = state.dark,
            uiStyle = state.uiStyle,
            dynamicColor = state.dynamicColor,
            seedId = state.seedColor,
            amoled = state.amoled,
        )

        return buildJsonObject {
            put("dark", state.dark)
            put("phase", state.phase.name)
            put("hasSnapshot", state.snapshot != null)
            put("themeMode", state.themeMode.name)
            put("fontScale", state.fontScale.scale.toDouble())
            put("fontScaleName", state.fontScale.name)
            put("version", version)
            put("routeHint", state.routeHint?.let { JsonPrimitive(it) } ?: JsonNull)
            put("ui", buildJsonObject {
                put("style", state.uiStyle.id)
                put("dynamicColor", state.dynamicColor)
                put("seedColor", state.seedColor)
                put("amoled", state.amoled)
                put("scheduleViewMode", state.scheduleViewMode)
                put("hideEmptyWeekend", state.hideEmptyWeekend)
                put("scheduleDays", state.scheduleDays)
                put("supportsDynamic", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            })
            put("palette", palette.toJsonObject())

            /*
             * 手动检查更新的结果。
             *
             * 原生那边是一枚 UpdateState（Idle/Checking/UpToDate/Available/Failed），
             * 这里压成一个 state 字符串 + 可选字段，Web 只负责显示和动画，不重复判断版本。
             */
            put("update", buildJsonObject {
                when (val u = state.updateState) {
                    is UpdateState.Idle -> put("state", "idle")
                    is UpdateState.Checking -> put("state", "checking")
                    is UpdateState.UpToDate -> put("state", "latest")
                    is UpdateState.Available -> {
                        put("state", "available")
                        put("version", u.info.version)
                        put("notes", u.info.notes)
                        put("url", u.info.apkUrl ?: u.info.pageUrl)
                    }
                    is UpdateState.Failed -> {
                        put("state", "failed")
                        put("message", u.message)
                    }
                }
            })

            /*
             * 导航栏的排布（顺序 + 显隐）原样交给 Web，而不是让 Web 自己写死五个 tab。
             *
             * 用户可以在设置里改顺序、藏页面，原生侧的 dock 已经跟着 [UiState.nav] 走；
             * Web 若继续用固定列表，改完顺序只有 Compose 那套生效——两套界面会不一致。
             */
            put("nav", buildJsonArray {
                state.nav.order.forEach { route ->
                    add(buildJsonObject {
                        put("id", routeId(route))
                        put("label", route.label)
                        put("visible", state.nav.isVisible(route))
                        put("canHide", state.nav.canHide(route))
                    })
                }
            })

            put("user", buildJsonObject {
                // 真实姓名与称呼分开给：设置页改「称呼」时不该把学籍姓名也换掉
                put("realName", state.snapshot?.user?.name.orEmpty())
                put("name", displayName(state))
                put("id", state.snapshot?.user?.id.orEmpty())
                put("loggedIn", loggedIn)
                put("readOnly", state.readOnly)
                put("expired", state.everExpired)
                put("nameMode", state.nameMode.name)
                put("nickname", state.nickname)
                put("haptics", state.haptics)
            })

            put("week", buildJsonObject {
                put("no", browsedWeek?.no ?: data?.currentWeek ?: 0)
                // 今天是第几周（和「周日」配对用）：课表可以翻到别的周去看，
                // 首页页头写的却是"今天"，跟着翻页跑就会出现"第 13 周 · 周日 11月22日"。
                put("todayNo", todayWeek?.no ?: data?.currentWeek ?: 0)
                put("total", weeks.size)
                put("termLabel", data?.term?.label.orEmpty())
                // 学期代码：手动考试默认记到"本学期"，靠它落分组
                put("termCode", TermCode.key(data?.term?.code.orEmpty()))
                put("start", todayWeek?.monday.orEmpty())
                put("end", todayWeek?.sunday.orEmpty())
            })
            put("weekIndex", clampedWeekIdx)

            put("today", buildJsonObject {
                put("date", todayStr)
                put("weekday", today.dayOfWeek.value - 1)
                put("label", WEEKDAYS.getOrElse(today.dayOfWeek.value - 1) { "" })
            })

            put("todayLessons", lessons(todayLessons))
            // 同一个坑：put() 的返回值是旧值，不能拿它做 elvis 的回退
            if (upcoming == null) put("next", JsonNull) else put("next", lesson(upcoming))

            // 下次上课：空闲态的第二行写「明天 11月23日 08:00 · Python核心编程」，
            // 要扫全学期——只在本周里找的话，周五下午就会显示成「没有更晚的课了」。
            // 注意：put() 返回的是「被覆盖掉的旧值」，新键恒为 null，
            // 所以这里不能写成 `?: put(JsonNull)` —— 那会把刚写进去的对象又抹成 null。
            if (nextClass == null) {
                put("nextClass", JsonNull)
            } else {
                put("nextClass", buildJsonObject {
                    put("label", nextDayLabel(nextClass.date, today))
                    put("date", nextClass.date.toString())
                    put("lessons", lessons(nextClass.lessons))
                })
            }

            // 学期进度卡：每周的课量画成一根竖条，本周高亮、已过高亮减半。
            put("weekLoads", buildJsonArray {
                weeks.forEach { w -> add(JsonPrimitive(w.lessons.size)) }
            })
            put("semesterPercent", semesterPercent)

            // 概览页「这一周」始终使用 todayWeek，不受课表翻周影响
            put("weekDays", weekDaysArray(todayWeek, todayStr))

            // 课表页整学期周数组，供横向滑动日期条与竖屏整周网格 60fps 本地切换
            put("allWeeks", buildJsonArray {
                weeks.forEach { w ->
                    add(buildJsonObject {
                        put("no", w.no)
                        put("start", w.monday)
                        put("end", w.sunday)
                        put("days", weekDaysArray(w, todayStr))
                    })
                }
            })

            put("stats", buildJsonObject {
                put("todayCount", todayLessons.size)
                put("weekCount", weekCount)
                put("examCount", upcomingExams.size)
                put("courses", stat.courses)
                put("credit", stat.credit)
                // 注意：JsonObjectBuilder.put() 返回的是"被覆盖的旧值"，新键恒为 null，
                // 所以不能写 `?.let { put(...) } ?: put(JsonNull)` —— elvis 分支会永远命中。
                put("avg", stat.avg?.let { JsonPrimitive(it) } ?: JsonNull)
                put("gpa", stat.gpa?.let { JsonPrimitive(it) } ?: JsonNull)
                put("excellent", stat.excellent)
            })

            put("exams", buildJsonArray {
                exams.forEach { e ->
                    add(buildJsonObject {
                        put("date", e.date)
                        put("startTime", e.startTime)
                        put("endTime", e.endTime)
                        put("course", e.course)
                        put("place", e.place)
                        put("note", e.note)
                        // 只有手动记录能改；教务来的考试没有 id，界面上不给编辑入口
                        put("id", e.id)
                        put("manual", e.manual)
                        put("seat", e.seat)
                        put("week", e.week)
                        // 归一后的学期键 + 分组用的标题：考试页按学期分组，和原生一致
                        put("term", TermCode.key(e.term))
                        put("termLabel", TermCode.key(e.term).ifBlank { "本学期" })
                    })
                }
            })

            put("grades", buildJsonObject {
                put("stat", stat(stat))
                put("terms", buildJsonArray { grades?.terms?.forEach { add(term(it)) } })
            })

            put("termOptions", buildJsonArray {
                add(buildJsonObject {
                    put("code", "")
                    put("label", "全部学期")
                })
                grades?.terms?.forEach { t ->
                    add(buildJsonObject {
                        put("code", t.name)
                        put("label", t.label)
                    })
                }
            })

            /*
             * 考试页的学期筛选。
             *
             * 学期列表取三处并集（考试里出现过的 + 当前学期 + 成绩里的）：
             * 只看考试会漏掉「这学期还没排考」的情况，用户就没法确认自己加的那条在哪。
             */
            put("examTerm", TermCode.key(state.examTerm))
            put("examTerms", buildJsonArray {
                add(buildJsonObject {
                    put("code", "")
                    put("label", "全部学期")
                })
                examTerms(state, exams).forEach { key ->
                    add(buildJsonObject {
                        put("code", key)
                        put("label", termChipLabel(key))
                    })
                }
            })

            /*
             * 概览卡片的排布。Web 目前只渲染其中几张（课程状态、考试、校园卡/电费…），
             * 但排布本身照原样给出：用户在设置里关掉的卡，Web 不能再画出来。
             */
            put("overview", buildJsonArray {
                state.overview.order.forEach { section ->
                    add(buildJsonObject {
                        put("id", sectionId(section))
                        put("label", section.label)
                        put("visible", state.overview.isVisible(section))
                        put("canHide", state.overview.canHide(section))
                    })
                }
            })

            put("card", buildJsonObject {
                put("bound", state.card.bound)
                put("hasBalance", state.card.hasBalance)
                put("balance", state.card.balance)
                put("cardNo", state.card.cardNo)
                put("holder", state.card.name)
                put("department", state.card.department)
                put("validUntil", state.card.validUntil)
                put("at", state.card.at)
                put("busy", state.card.busy)
                put("error", state.card.error?.let { JsonPrimitive(it) } ?: JsonNull)
                put("canRecharge", state.card.canRecharge)
                put("recharging", state.card.recharging)
                put("rechargeError", state.card.rechargeError?.let { JsonPrimitive(it) } ?: JsonNull)
            })

            // 寝室电费：概览 hero 里和校园卡上下并列的那一条
            put("power", buildJsonObject {
                put("building", state.power.building)
                put("room", state.power.room)
                put("kwh", state.power.kwh)
                put("money", state.power.money)
                put("subsidy", state.power.subsidy)
                put("subsidyMoney", state.power.subsidyMoney)
                put("at", state.power.at)
                put("busy", state.power.busy)
                put("error", state.power.error?.let { JsonPrimitive(it) } ?: JsonNull)
                put("canRecharge", state.power.canRecharge)
                put("recharging", state.power.recharging)
                put("rechargeError", state.power.rechargeError?.let { JsonPrimitive(it) } ?: JsonNull)
                put("devices", buildJsonArray {
                    state.power.devices.forEach { device ->
                        add(buildJsonObject {
                            put("roomId", device.roomId)
                            put("device", device.device)
                            put("buildName", device.buildName)
                            put("room", device.room)
                            put("syl", device.syl)
                        })
                    }
                })
                put("dailyKwh", state.power.dailyKwh?.let { JsonPrimitive(it) } ?: JsonNull)
                put("daysLeft", state.power.daysLeft?.let { JsonPrimitive(it) } ?: JsonNull)
                put("depleteDate", state.power.depleteDate)
                put("forecastText", state.power.forecastText)
                put("sampleCount", state.power.sampleCount)
                put("recentUsage", buildJsonArray {
                    state.power.recentUsage.forEach { day ->
                        add(buildJsonObject {
                            put("date", day.date)
                            put("kwh", day.kwh)
                        })
                    }
                })
            })

            // 教务自动登录 / 本地记忆：与统一身份认证那套完全独立
            put("eduAuto", buildJsonObject {
                put("enabled", state.eduAuto.enabled)
                put("busy", state.eduAuto.busy)
                put("error", state.eduAuto.error?.let { JsonPrimitive(it) } ?: JsonNull)
            })

            // 统一身份本地账号密码（含可选自动过滑块重登开关与重登自检状态）
            put("ssoAuto", buildJsonObject {
                put("enabled", state.ssoAuto.enabled)
                put("busy", state.ssoAuto.busy)
                put("error", state.ssoAuto.error?.let { JsonPrimitive(it) } ?: JsonNull)
                put("autoLogin", state.ssoAuto.autoLogin)
                put("blockedReason", state.ssoAuto.blockedReason)
                put("testBusy", state.ssoAuto.testBusy)
                put("testOk", state.ssoAuto.testOk?.let { JsonPrimitive(it) } ?: JsonNull)
                put("testMessage", state.ssoAuto.testMessage?.let { JsonPrimitive(it) } ?: JsonNull)
            })

            put("eduRefresh", buildJsonObject {
                put("enabled", state.eduRefresh.enabled)
                put("minutes", state.eduRefresh.minutes)
                put("at", state.eduRefresh.at)
            })
            put("cardRefresh", buildJsonObject {
                put("enabled", state.cardRefresh.enabled)
                put("minutes", state.cardRefresh.minutes)
                put("at", state.cardRefresh.at)
            })

            put("notify", buildJsonObject {
                put("classReminderOn", state.notify.classReminderOn)
                put("powerLowAlertOn", state.notify.powerLowAlertOn)
                put("checkinReminderOn", state.notify.checkinReminderOn)
                put("keepAliveOn", state.notify.keepAliveOn)
                put("keepAliveLastAt", state.notify.keepAliveLastAt)
                put("keepAliveLastSummary", state.notify.keepAliveLastSummary)
                put("notificationsAllowed", state.notify.notificationsAllowed)
                put("ignoringBatteryOptimizations", state.notify.ignoringBatteryOptimizations)
                put("exactAlarmAllowed", state.notify.exactAlarmAllowed)
                put("keepAliveScheduled", state.notify.keepAliveScheduled)
                put("watchdogScheduled", state.notify.watchdogScheduled)
                put("probeBusy", state.notify.probeBusy)
            })

            put("checkin", buildJsonObject {
                val c = state.checkin
                put("bound", c.bound)
                put("busy", c.busy)
                put("locating", c.locating)
                put("signing", c.signing)
                put("loaded", c.loaded)
                put("cqfs", c.cqfs)
                put("kqrq", c.kqrq)
                put("inDate", c.inDate)
                put("inTime", c.inTime)
                put("hasQd", c.hasQd)
                put("qdsj", c.qdsj)
                put("isZcgs", c.isZcgs)
                put("isWg", c.isWg)
                put("isQj", c.isQj)
                put("isCqmd", c.isCqmd)
                put("canSign", c.canSign)
                put("statusText", c.statusText)
                put("nearestName", c.nearestName)
                put("distanceMeters", c.distanceMeters?.let { JsonPrimitive(it) } ?: JsonNull)
                put("allowMeters", c.allowMeters?.let { JsonPrimitive(it) } ?: JsonNull)
                put("inRange", c.inRange?.let { JsonPrimitive(it) } ?: JsonNull)
                put("accuracyMeters", c.accuracyMeters?.let { JsonPrimitive(it) } ?: JsonNull)
                put("at", c.at)
                put("message", c.message?.let { JsonPrimitive(it) } ?: JsonNull)
                put("messageErr", c.messageErr)
                put("error", c.error?.let { JsonPrimitive(it) } ?: JsonNull)
            })

            put("bath", buildJsonObject {
                val b = state.bath
                put("bound", b.bound)
                put("busy", b.busy)
                put("ordering", b.ordering)
                put("revoking", b.revoking)
                put("terminalsBusy", b.terminalsBusy)
                put("loaded", b.loaded)
                put("defaultCode", b.defaultCode)
                put("selectedCode", b.selectedCode)
                put("selectedSlot", b.selectedSlot)
                put("freeTerminals", b.freeTerminals?.let { JsonPrimitive(it) } ?: JsonNull)
                put("bathrooms", buildJsonArray {
                    b.bathrooms.forEach { r ->
                        add(buildJsonObject {
                            put("code", r.code)
                            put("name", r.name)
                            put("sex", r.sex)
                            put("openTime", r.openTime)
                            put("closeTime", r.closeTime)
                            put("slots", buildJsonArray {
                                r.slots.forEach { slot -> add(JsonPrimitive(slot)) }
                            })
                        })
                    }
                })
                val ao = b.activeOrder
                if (ao == null) {
                    put("activeOrder", JsonNull)
                } else {
                    put("activeOrder", buildJsonObject {
                        put("orderNo", ao.orderNo)
                        put("bathroomCode", ao.bathroomCode)
                        put("bathroomName", ao.bathroomName)
                        put("orderDate", ao.orderDate)
                        put("beginTime", ao.beginTime)
                        put("endTime", ao.endTime)
                        put("verificationCode", ao.verificationCode)
                        put("verificationType", ao.verificationType)
                    })
                }
                put("history", buildJsonArray {
                    b.history.forEach { h ->
                        add(buildJsonObject {
                            put("bathroomName", h.bathroomName)
                            put("status", h.status)
                            put("orderDate", h.orderDate)
                            put("beginTime", h.beginTime)
                            put("endTime", h.endTime)
                            put("verificationCode", h.verificationCode)
                        })
                    }
                })
                put("at", b.at)
                put("message", b.message?.let { JsonPrimitive(it) } ?: JsonNull)
                put("messageErr", b.messageErr)
                put("error", b.error?.let { JsonPrimitive(it) } ?: JsonNull)
            })

            put("dav", buildJsonObject {
                put("server", state.dav.server)
                put("directory", state.dav.directory)
                put("user", state.dav.user)
                put("hasPassword", state.dav.hasPassword)
                put("file", state.dav.file)
                put("autoUpload", state.dav.autoUpload)
                put("autoDownload", state.dav.autoDownload)
                put("configured", state.dav.configured)
                put("busy", state.dav.busy)
                put("busyLabel", state.dav.busyLabel)
                put("lastAt", state.dav.lastAt)
                put("tested", state.dav.tested?.let { JsonPrimitive(it) } ?: JsonNull)
                put("message", state.dav.message?.let { JsonPrimitive(it) } ?: JsonNull)
                put("messageOk", state.dav.messageOk)
                put("pendingImport", state.dav.pendingImport?.let { plan ->
                    buildJsonObject { put("summary", importSummary(plan)) }
                } ?: JsonNull)
            })

            put("toast", state.toast?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("lastSync", state.lastSyncAt)

            /*
             * 刷新的三种现场：进行中、结果标记、失败原因。
             *
             * 一起推而不是各自成键：Web 的下拉指示器要在一个地方决定"转圈 / 已更新 / 说明"，
             * 分成三条流只会让它自己再做一次合并。
             */
            put("refresh", buildJsonObject {
                put("busy", state.refreshing)
                put("mark", state.refreshMark.name)
                put("reason", state.refreshReason?.let { JsonPrimitive(it) } ?: JsonNull)
            })
        }.toString()
    }

    /* ---------------------------------------------------------------- */

    private fun weekDaysArray(w: Week?, todayStr: String) = buildJsonArray {
        if (w != null) {
            w.days.forEach { d ->
                add(buildJsonObject {
                    put("date", d.date)
                    put("weekday", d.weekday)
                    // 快照里的 weekday 是 1..7（周一=1），数组是 0 基
                    put("label", WEEKDAYS.getOrElse(d.weekday - 1) { "" })
                    put("isToday", d.date == todayStr)
                    put("lessons", lessons(w.lessonsOn(d.date)))
                })
            }
        }
    }

    private fun lessons(list: List<Lesson>) = buildJsonArray {
        list.forEach { add(lesson(it)) }
    }

    private fun lesson(l: Lesson) = buildJsonObject {
        put("course", l.course)
        put("teacher", l.teacher)
        put("place", l.place)
        put("startTime", l.startTime)
        put("endTime", l.endTime)
        put("sectionLabel", l.sectionLabel)
        // 概览的「这一周」缩略网格要按「第几大节 × 周几」排格子，缺这一项就画不出空档
        put("startSection", l.startSection)
        // 横屏的整周网格按节次落格，跨度要用 endSection - startSection；只给开始节算不出高度
        put("endSection", l.endSection)
        put("periods", l.periods)
        put("weekday", l.weekday)
    }

    /**
     * 教务考次 + 手动记录，按 [com.luolit.app.data.ManualExam.merge] 的规则合并。
     *
     * 这里不再裁掉已过的考试：考试页要按学期回看，只给未来 12 条会让「上个学期考了什么」
     * 永远查不到。首页的"待考"计数改由调用方按日期另算。
     */
    private fun mergeExams(state: UiState): List<Exam> {
        val fromServer = state.snapshot?.data?.exams.orEmpty()
        return ManualExam.merge(fromServer, state.manualExams)
    }

    /** 考试的学期 + 当前学期 + 成绩的学期，归一去重后倒序。 */
    private fun examTerms(state: UiState, exams: List<Exam>): List<String> {
        val data = state.snapshot?.data
        return TermCode.merge(
            exams.map { it.term } + listOf(data?.term?.code.orEmpty()),
            data?.grades?.terms.orEmpty().map { it.name },
        )
    }

    /** 筛选胶囊上的极简标签：`25–26 秋`，一行要放下四五个学期。 */
    private fun termChipLabel(code: String): String {
        val key = TermCode.key(code)
        val match = Regex("""(\d{4})-(\d{4})-S([12])""").matchEntire(key) ?: return key
        val (start, _, half) = match.destructured
        return "${start.takeLast(2)}–%02d %s".format((start.toInt() + 1) % 100, if (half == "1") "秋" else "春")
    }

    /**
     * 导入确认框里的一句话摘要。
     *
     * 原生侧也有一份 `bundleSummary`，但那是给 toast 用的短句；这里要能说清"会覆盖什么"，
     * 所以把数据量与来源一起给出来，让用户能判断要不要点头。
     */
    private fun importSummary(plan: com.luolit.app.data.ImportPlan): String {
        val bundle = plan.bundle
        val parts = mutableListOf<String>()
        val weeks = bundle.snapshot?.data?.weeks?.size ?: 0
        if (weeks > 0) parts += "$weeks 周课表"
        val exams = (bundle.snapshot?.data?.exams?.size ?: 0) + bundle.manualExams.size
        if (exams > 0) parts += "$exams 场考试"
        if (bundle.card != null) parts += "校园卡余额"
        val from = bundle.from.ifBlank { "其他设备" }
        val head = if (plan.overwritesData) "来自 $from · 会覆盖本机数据" else "来自 $from"
        return if (parts.isEmpty()) head else "$head · ${parts.joinToString("、")}"
    }

    /** 概览首行的称呼：真实姓名 or 昵称（空则「同学」）。 */
    private fun displayName(state: UiState): String {
        val real = state.snapshot?.user?.name.orEmpty()
        return when (state.nameMode) {
            NameMode.Real -> real
            NameMode.Nick -> state.nickname.ifBlank { "同学" }
        }
    }

    private fun stat(s: Stat) = buildJsonObject {
        put("courses", s.courses)
        put("credit", s.credit)
        put("avg", s.avg?.let { JsonPrimitive(it) } ?: JsonNull)
        put("gpa", s.gpa?.let { JsonPrimitive(it) } ?: JsonNull)
        put("excellent", s.excellent)
    }

    private fun term(t: GradeTerm) = buildJsonObject {
        put("name", t.name)
        put("label", t.label)
        put("stat", stat(t.stat))
        put("items", buildJsonArray {
            t.items.forEach { item ->
                add(buildJsonObject {
                    put("course", item.course)
                    put("credit", item.credit)
                    put("score", item.score?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("scoreText", item.scoreText)
                    put("gp", item.gp?.let { JsonPrimitive(it) } ?: JsonNull)
                })
            }
        })
    }
}
