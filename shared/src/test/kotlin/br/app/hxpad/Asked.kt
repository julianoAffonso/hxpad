package br.app.hxpad

import org.json.JSONObject

/** What the person is being asked: in the conversation, or, for the two that are the app's own, on its screen. */
internal val Assistant.asked: Ask? get() = running?.question?.takeIf { it.answered.count > 0 }?.ask ?: state.value.asks

/** The person's answer, by the way it takes: the assistant's answer_question with the question's id, or the app's screen. */
internal fun Assistant.reply(model: HxViewModel, ask: Ask, yes: Boolean) {
    val job = running
    val q = job?.question?.takeIf { it.ask === ask } ?: return answer(ask, yes)
    AssistantTools(model, { this }, job.who, 1, who = job.who).call("answer_question", JSONObject().put("job", job.id).put("question_id", q.id).put("yes", yes))
}

/** A tool called as an assistant does it: what asks the person or takes long is followed with job_status to its end. */
internal fun AssistantTools.through(tool: String, args: JSONObject): JSONObject {
    var out = call(tool, args)
    val job = out.optString("job")
    val end = System.currentTimeMillis() + 40_000
    while (job.isNotEmpty() && out.optString("state") in listOf(Job.WAITING, Job.WORKING, Job.DOWNLOADING, Job.WRITING) && System.currentTimeMillis() < end) {
        Thread.sleep(5)
        out = call("job_status", JSONObject().put("job", job))
        if (out.optString("state") in listOf(Job.NOT_DONE, Job.CANCELLED)) throw Refused(out.getString("message"))
    }
    return out
}
