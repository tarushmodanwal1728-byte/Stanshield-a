package com.stans.stanshield

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class FamilyMember(
    val slotId: String,
    val displayName: String,
    val mobileNumber: String,
    val gmailId: String,
    val last4Digits: String
)

object FamilyProfileManager {
    private const val PREFS = "suraksha_family_prefs"
    private const val KEY_LIST = "family_members_json"

    fun saveMember(context: Context, member: FamilyMember) {
        val list = getAllMembers(context).filter { it.slotId != member.slotId }.toMutableList()
        list.add(member)
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(JSONObject().apply {
                put("slotId", m.slotId)
                put("displayName", m.displayName)
                put("mobileNumber", m.mobileNumber)
                put("gmailId", m.gmailId)
                put("last4Digits", m.last4Digits)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LIST, arr.toString()).apply()
    }

    fun getAllMembers(context: Context): List<FamilyMember> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<FamilyMember>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(FamilyMember(
                o.optString("slotId"),
                o.optString("displayName"),
                o.optString("mobileNumber"),
                o.optString("gmailId"),
                o.optString("last4Digits")
            ))
        }
        return out
    }

    fun identifyAccountOwner(context: Context, message: String): FamilyMember? {
        return getAllMembers(context).find { m ->
            m.last4Digits.length == 4 && message.contains(m.last4Digits)
        }
    }
}