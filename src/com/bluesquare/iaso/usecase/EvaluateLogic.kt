package com.bluesquare.iaso.usecase

import io.github.jamsesso.jsonlogic.JsonLogic
import io.github.jamsesso.jsonlogic.ast.JsonLogicParseException
import org.javarosa.core.model.utils.DateUtils
import org.json.JSONObject
import java.util.Calendar
import java.util.Date

object EvaluateLogic {

    operator fun invoke(
        logic: JSONObject,
        data: Map<String, Any?>,
        now: Long = System.currentTimeMillis(),
    ) = invoke(logic.toString(0), data, now) // don't call logic.toString(), it will eat the JSONException

    operator fun invoke(
        logic: String,
        data: Map<String, Any?>,
        now: Long = System.currentTimeMillis(),
    ): Any? = try {
        JsonLogic().apply(
            logic, data + mapOf(
                JSON_LOGIC_CURRENT_DATETIME_KEY to now,
                JSON_LOGIC_CURRENT_TIME_KEY to now.timeOfDayInSeconds,
                JSON_LOGIC_CURRENT_DATE_KEY to DateUtils.roundDate(Date(now)).time,
            )
        )
    } catch (e: JsonLogicParseException) {
        logic
    }

    private val Calendar.timeOfDayInSeconds
        get(): Long {
            return get(Calendar.HOUR_OF_DAY) * SECONDS_IN_HOUR +
                get(Calendar.MINUTE) * SECONDS_IN_MINUTE +
                get(Calendar.SECOND)
        }

    private val Long.timeOfDayInSeconds
        get(): Long = Calendar.getInstance().apply { timeInMillis = this@timeOfDayInSeconds }.timeOfDayInSeconds


    private const val JSON_LOGIC_CURRENT_TIME_KEY = "current_time"
    private const val JSON_LOGIC_CURRENT_DATETIME_KEY = "current_datetime"
    private const val JSON_LOGIC_CURRENT_DATE_KEY = "current_date"
    private const val SECONDS_IN_HOUR = 3600L
    private const val SECONDS_IN_MINUTE = 60L
}