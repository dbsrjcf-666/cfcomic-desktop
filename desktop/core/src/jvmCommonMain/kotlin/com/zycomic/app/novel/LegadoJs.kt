package com.zycomic.app.novel

import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ScriptableObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Legado `@js:` 规则的受限执行环境。
 *
 * 只暴露少量变量（result / baseUrl / key / page），禁止访问任何 Java 类，
 * 并限制单次执行时间，避免书源里的恶意脚本拿到文件/网络权限。
 */
object LegadoJs {

    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "legado-js").apply { isDaemon = true }
    }

    /** 用于 HTML 转义/反转等常见操作的便捷函数。 */
    private const val PRELUDE = """
        function escape(s) { return String(s == null ? '' : s); }
        function trim(s) { return escape(s).trim(); }
        function match(s, re) { var m = new RegExp(re).exec(escape(s)); return m ? m[0] : ''; }
        function replace(s, re, to) { return escape(s).replace(new RegExp(re, 'g'), to); }
        function join(a, sep) { return a ? a.join(sep || '\n') : ''; }
        function base64Decode(s) {
            var chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=';
            var str = String(s).replace(/=+$/, '');
            var out = '';
            for (var bc = 0, bs = 0, buffer, i = 0; (buffer = str.charAt(i++)); ) {
                buffer = chars.indexOf(buffer);
                if (~buffer) {
                    bs = bc % 4 ? bs * 64 + buffer : buffer;
                    if (bc++ % 4) out += String.fromCharCode(255 & (bs >> ((-2 * bc) & 6)));
                }
            }
            return out;
        }
    """

    /**
     * 执行一段 JS，返回字符串结果。
     *
     * @param result 上一条规则的结果（Legado 的 `result` 变量）
     * @param baseUrl 当前书源站点
     * @param keyword 搜索关键词（可选）
     */
    fun eval(
        script: String,
        result: String = "",
        baseUrl: String = "",
        keyword: String = "",
        timeoutMs: Long = 4_000,
    ): String? {
        val code = script.trim()
        if (code.isEmpty()) return null
        val task = java.util.concurrent.Callable {
            val context = Context.enter()
            try {
                context.optimizationLevel = -1
                context.languageVersion = Context.VERSION_ES6
                context.setClassShutter(object : ClassShutter {
                    override fun visibleToScripts(fullClassName: String): Boolean = false
                })
                val scope = context.initStandardObjects()
                ScriptableObject.putProperty(scope, "result", result)
                ScriptableObject.putProperty(scope, "baseUrl", baseUrl)
                ScriptableObject.putProperty(scope, "key", keyword)
                ScriptableObject.putProperty(scope, "page", 1)
                context.evaluateString(scope, PRELUDE, "prelude", 1, null)
                val value = context.evaluateString(scope, code, "legado", 1, null)
                org.mozilla.javascript.ScriptRuntime.toString(value)
            } finally {
                Context.exit()
            }
        }
        return runCatching {
            val future = executor.submit(task)
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    /** 把 `<js>...</js>` 模板片段替换成执行结果（Legado 的 URL 规则常见写法）。 */
    fun renderTemplate(template: String, baseUrl: String, keyword: String): String {
        var output = template
        val regex = Regex("<js>([\\s\\S]*?)</js>", RegexOption.IGNORE_CASE)
        repeat(8) {
            val match = regex.find(output) ?: return output
            val script = match.groupValues[1]
            val value = eval(script, baseUrl = baseUrl, keyword = keyword).orEmpty()
            output = output.replaceRange(match.range, value)
        }
        return output
    }

    /** 处理 URL 里的 `{{表达式}}` 内联 JS（先替换 key/page 占位符）。 */
    fun renderInline(template: String, baseUrl: String, keyword: String): String {
        var output = template.replace("{{key}}", keyword).replace("{{page}}", "1")
        val regex = Regex("\\{\\{([\\s\\S]*?)\\}\\}")
        repeat(8) {
            val match = regex.find(output) ?: return output
            val code = match.groupValues[1].trim()
            if (code.isEmpty()) return output
            val value = eval(code, baseUrl = baseUrl, keyword = keyword).orEmpty()
            output = output.replaceRange(match.range, value)
        }
        return output
    }

    /** `@js:` 规则：result 为上一步 CSS 结果。 */
    fun evalField(script: String, result: String, baseUrl: String, keyword: String = ""): String? {
        val code = script.trim().removePrefix("@js:").trim()
        if (code.isEmpty()) return null
        return eval(code, result = result, baseUrl = baseUrl, keyword = keyword)
    }
}
