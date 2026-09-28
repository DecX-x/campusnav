package com.example.campusnav.navigation

object InstructionGenerator {
    fun startNavigation(destinationName: String): String {
        return NavigationSpeechTemplates.navigationStarted(destinationName)
    }

    fun stepInstruction(step: RouteStep, isLast: Boolean): String {
        return NavigationSpeechTemplates.routeStep(
            fromLocation = step.fromNode.name,
            toLocation = step.toNode.name,
            direction = step.edge.direction,
            steps = NavigationSpeechTemplates.estimatedSteps(step.edge.distanceMeters),
            landmark = step.edge.landmark,
            isLast = isLast,
        )
    }

    fun arrived(destinationName: String): String {
        return "Anda telah sampai di $destinationName."
    }

    fun destinationNotFound(): String {
        return "Tujuan tidak ditemukan. Silakan ulangi perintah."
    }

    fun commandNotRecognized(): String {
        return "Perintah belum dikenali. Silakan ulangi."
    }

    fun navigationCancelled(): String {
        return "Navigasi dihentikan."
    }

    fun repeatInstruction(instruction: String): String {
        return instruction
    }
}
