package app.tapedeck.ui.common

import android.content.res.Resources
import app.tapedeck.R
import app.tapedeck.engine.StageLine
import app.tapedeck.engine.StageProgress

fun Resources.stageText(line: StageLine, withEta: Boolean): String = when (line) {
    is StageLine.Downloading -> {
        val eta = line.etaSeconds
        if (withEta && eta != null) {
            getString(R.string.stage_downloading_eta, line.percent, StageProgress.formatEta(eta))
        } else {
            getString(R.string.stage_downloading, line.percent)
        }
    }
    is StageLine.Transcoding -> {
        val percent = line.percent
        val minutes = line.etaMinutes
        when {
            percent == null -> getString(R.string.stage_transcoding_unknown)
            withEta && line.etaUnderMinute -> getString(R.string.stage_transcoding_eta_under_minute, percent)
            withEta && minutes != null -> getString(R.string.stage_transcoding_eta, percent, minutes)
            else -> getString(R.string.stage_transcoding, percent)
        }
    }
    StageLine.Processing -> getString(R.string.stage_processing)
    is StageLine.Saving -> getString(R.string.stage_saving, line.percent)
}
