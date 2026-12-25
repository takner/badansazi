import groovy.json.JsonSlurper
import java.time.LocalDate

// Check the shipped source itself, including on assemble-only builds. No external schema tools.
val catalogFile = layout.projectDirectory.file("src/main/assets/catalog.json")
val validateCatalog by tasks.registering {
    inputs.file(catalogFile)
    doLast {
        val root = JsonSlurper().parse(catalogFile.asFile, "UTF-8") as Map<*, *>
        require(root["catalogVersion"] == 1)
        val rows = (root["exercises"] as List<*>).map { it as Map<*, *> }
        val ids = rows.map { it["id"] }.toSet()
        require(rows.size >= 40 && ids.size == rows.size) { "v1 requires at least 40 distinct exercises" }

        val key = Regex("[a-z][a-z0-9_]*")
        val allowedTags = "AXIAL OVERHEAD DEEP_KNEE HIP_HINGE GRIP SHOULDER_EXTENSION HIGH_BRACING SPINAL_FLEXION FLOOR_CONTACT".split(" ")
        for (row in rows) {
            val id = row["id"] as String
            fun valid(ok: Boolean, field: String) = require(ok) { "$id: invalid $field" }
            fun strings(field: String): List<String> {
                val values = row[field] as? List<*> ?: error("$id: missing array $field")
                return values.map { it as String }.also { valid(it.distinct() == it && it.none(String::isBlank), field) }
            }
            valid(key.matches(id), "id")
            for (field in listOf("nameFa", "nameEn")) valid((row[field] as String).isNotBlank(), field)
            valid(row["primaryMuscle"] in "CHEST BACK SHOULDERS BICEPS TRICEPS QUADS HAMSTRINGS GLUTES CALVES CORE".split(" "), "primaryMuscle")
            valid(row["bodyPosition"] in "STANDING SEATED LYING_ON_BENCH LYING_ON_MACHINE HANGING SUPPORTED".split(" "), "bodyPosition")
            valid(row["loadType"] in "PER_HAND TOTAL PLATES_ADDED MACHINE_STACK BODYWEIGHT".split(" "), "loadType")
            val gear = strings("requiredEquipmentTypes")
            valid(row["equipmentType"] in gear && gear.all(key::matches), "requiredEquipmentTypes")
            valid((row["repMin"] as Int) in 1..(row["repMax"] as Int), "rep range")
            valid(row["clusterEligible"] is Boolean && row["autoLoad"] is Boolean, "prescription flags")
            val implements = if (row["loadType"] == "PER_HAND" && id !in setOf("one_arm_dumbbell_row", "supported_dumbbell_calf_raise")) 2 else 1
            valid(row["implementCount"] == implements, "implementCount")
            valid(strings("tags").all { it in allowedTags && it != "FLOOR_CONTACT" }, "tags")
            valid(strings("substitutes").all { it in ids && it != id }, "substitutes")
            valid(strings("cuesFa").size in 2..4, "cuesFa")
            if (row.containsKey("webCuesFa")) valid(strings("webCuesFa").size == 2, "webCuesFa")
            if (row.containsKey("youtubeVideoId")) {
                valid(Regex("[a-zA-Z0-9_-]{11}").matches(row["youtubeVideoId"] as String), "youtubeVideoId")
                valid((row["youtubeVerifiedBy"] as String).isNotBlank(), "youtubeVerifiedBy")
                LocalDate.parse(row["youtubeVerifiedAt"] as String)
            }
        }
    }
}

tasks.named("preBuild") { dependsOn(validateCatalog) }
