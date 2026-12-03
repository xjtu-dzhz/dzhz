package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.hello.HelloProfile
import com.xjtu.toolbox.ywtb.UserInfo
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 插件资料契约自己的模型。不要直接序列化 [HelloProfile]：宿主内部模型包含出生日期、校园卡号、
 * 头像地址和教师电话，而且以后增字段时不该无意间扩大插件可见范围。
 */
internal data class PluginUserProfile(
    val name: String,
    val studentId: String,
    val identityType: String,
    val organization: String,
    val grade: Int,
    val campus: String,
    val academy: String,
    val department: String,
    val major: String,
    val className: String,
) {
    fun hasContent(): Boolean = name.isNotBlank() || studentId.isNotBlank() ||
        identityType.isNotBlank() || organization.isNotBlank() || grade > 0 ||
        campus.isNotBlank() || academy.isNotBlank() || department.isNotBlank() ||
        major.isNotBlank() || className.isNotBlank()
}

internal fun isStablePluginAccount(before: String, loginBefore: String, after: String?, loginAfter: String): Boolean =
    before == loginBefore && before == after && before == loginAfter

internal fun pluginUserProfile(hello: HelloProfile?, ywtb: UserInfo?): PluginUserProfile =
    PluginUserProfile(
        name = hello?.name.orEmpty().ifBlank { ywtb?.userName.orEmpty() },
        studentId = hello?.sno.orEmpty(),
        identityType = ywtb?.identityTypeName.orEmpty(),
        organization = ywtb?.organizationName.orEmpty()
            .ifBlank { hello?.departmentName.orEmpty() },
        grade = hello?.grade ?: 0,
        campus = hello?.campusName.orEmpty(),
        academy = hello?.academyName.orEmpty(),
        department = hello?.departmentName.orEmpty(),
        major = hello?.professionName.orEmpty(),
        className = hello?.className.orEmpty(),
    )

internal fun pluginUserProfileJson(hello: HelloProfile?, ywtb: UserInfo?): String {
    val profile = pluginUserProfile(hello, ywtb)
    if (!profile.hasContent()) return pluginUserProfileError("profile_unavailable")
    return buildJsonObject {
        put("ok", true)
        put("profile", buildJsonObject {
            put("name", profile.name)
            put("studentId", profile.studentId)
            put("identityType", profile.identityType)
            put("organization", profile.organization)
            put("grade", profile.grade)
            put("campus", profile.campus)
            put("academy", profile.academy)
            put("department", profile.department)
            put("major", profile.major)
            put("className", profile.className)
        })
    }.toString()
}

internal fun pluginUserProfileError(reason: String): String = buildJsonObject {
    put("ok", false)
    put("error", reason)
}.toString()
