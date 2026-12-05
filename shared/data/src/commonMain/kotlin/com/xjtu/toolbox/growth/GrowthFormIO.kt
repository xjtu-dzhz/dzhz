package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

/** 字典与附件在各个 EMAP 业务间共用协议，但始终使用该业务自己的会话。 */
class GrowthFormIO(private val site: SiteSession, private val referer: String) {
    private suspend fun request(path: String, body: RequestBody, write: Boolean = false, onWriteStarted: () -> Unit = {}): JsonObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(growthUrl(path)).header("Referer", referer).header("X-Requested-With", "XMLHttpRequest").post(if (write) body.growthOneShot() else body).build()
        val loginEpoch = site.loginEpoch
        if (write) onWriteStarted()
        val reply = if (write) site.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build().newCall(req).execute()
            else site.executeWithReAuth(req, followRedirects = false)
        reply.use {
            val text = it.body.string()
            if (site.isAuthFailureResponse(it, text.take(4096))) throw AuthExpiredException("成长支持", failedLoginEpoch = loginEpoch)
            if (!it.isSuccessful) throw IOException("学校表单服务返回 HTTP ${it.code}")
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw IOException("学校表单服务未返回有效数据")
            if (root["code"] != null && root.text("code") != "0") throw IOException(root.text("msg").ifBlank { "学校表单请求失败" })
            if (root["success"] != null && !root.flag("success")) throw IOException(root.text("msg").ifBlank { "学校未确认表单操作" })
            root
        }
    }
    suspend fun options(field: GrowthField, parent: String = ""): List<GrowthOption> {
        (field.spec["nativeOptions"] as? JsonArray)?.let { options ->
            val values = options.map { raw ->
                val option = raw as? JsonObject ?: error("原生选项格式变化")
                GrowthOption(option.text("id"), option.text("name"), false).also { require(it.id.isNotBlank() && it.label.isNotBlank()) }
            }
            require(values.map { it.id }.distinct().size == values.size) { "原生选项编号重复" }
            return values
        }
        require(field.optionsUrl.isNotBlank()) { "学校没有返回字段选项地址" }
        val path = if (field.optionsUrl.startsWith('/')) field.optionsUrl else {
            val base = referer.toHttpUrl()
            base.resolve(field.optionsUrl)?.toString() ?: error("选项地址无效")
        }
        val body = FormBody.Builder().apply {
            if (field.kind == "tree") add("pId", parent)
        }.build()
        return growthOptions(request(path, body))
    }
    suspend fun attachments(token: String): List<GrowthAttachment> {
        if (token.isBlank()) return emptyList()
        require(token.matches(Regex("[A-Za-z0-9_-]+"))) { "附件标识无效" }
        return growthRows(request("/xsfw/sys/emapcomponent/file/getUploadedAttachment/$token.do", FormBody.Builder().build())).mapNotNull {
            val path = it.text("fileUrl").ifBlank { it.text("url") }
            if (path.isBlank()) null else GrowthAttachment(it.text("name").ifBlank { it.text("fileName") }.ifBlank { "附件" }, growthUrl(path))
        }
    }
    suspend fun upload(token: String, name: String, bytes: ByteArray, types: List<String>, maxKiB: Int, limit: Int, auth: JsonObject = JsonObject(emptyMap()), onWriteStarted: () -> Unit = {}): String {
        require(maxKiB in 1..20_480 && limit in 1..100)
        require(bytes.isNotEmpty() && bytes.size <= maxKiB * 1024) { "文件超过学校允许的大小" }
        require(name.substringAfterLast('.', "").lowercase() in types) { "不支持此文件格式" }
        require(token.isBlank() || token.matches(Regex("[A-Za-z0-9_-]+"))) { "附件标识无效" }
        // 单文件字段（limit == 1）重新上传时生成新 token 替换原附件，避免因已有 1 个附件被上限卡死无法更正误选文件。
        val replaceSingle = limit == 1 && token.isNotBlank()
        if (!replaceSingle && token.isNotBlank()) require(attachments(token).size < limit) { "最多上传 $limit 个附件" }
        val scope = if (token.isBlank() || replaceSingle) UUID.randomUUID().toString().replace("-", "") else token.dropLast(1)
        val next = if (token.isBlank() || replaceSingle) scope + "1" else token
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("scope", scope)
            .addFormDataPart("fileToken", next).addFormDataPart("size", "$maxKiB").addFormDataPart("storeId", "file").addFormDataPart("isSingle", if (limit == 1) "1" else "0")
        types.forEach { body.addFormDataPart("type", it) }
        auth.forEach { (key, value) -> body.addFormDataPart(key, value.growthText()) }
        body.addFormDataPart("files[]", name.replace(Regex("[\\r\\n\\\"]"), "_"), bytes.toRequestBody("application/octet-stream".toMediaType()))
        val root = request("/xsfw/sys/emapcomponent/file/uploadTempFileAsAttachment.do", body.build(), write = true, onWriteStarted = onWriteStarted)
        require(root.flag("success")) { "学校未确认附件上传成功" }
        return next
    }
}
