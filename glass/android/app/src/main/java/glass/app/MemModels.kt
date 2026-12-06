package glass.app

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive

data class MemFact(val id: String, val text: String, val category: String, val sensitive: Boolean) {
    companion object {
        fun from(o: JsonObject) = MemFact(
            o["id"]!!.jsonPrimitive.content, o["text"]!!.jsonPrimitive.content,
            o["category"]!!.jsonPrimitive.content, o["sensitive"]!!.jsonPrimitive.boolean,
        )
    }
}

data class MemVocab(val id: String, val word: String, val isName: Boolean) {
    companion object {
        fun from(o: JsonObject) = MemVocab(o["id"]!!.jsonPrimitive.content, o["word"]!!.jsonPrimitive.content, o["is_name"]!!.jsonPrimitive.boolean)
    }
}
