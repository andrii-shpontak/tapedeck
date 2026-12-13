package app.tapedeck.data

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun kindToString(value: DownloadKind): String = value.name

    @TypeConverter
    fun stringToKind(value: String): DownloadKind = DownloadKind.valueOf(value)

    @TypeConverter
    fun statusToString(value: DownloadStatus): String = value.name

    @TypeConverter
    fun stringToStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)

    @TypeConverter
    fun videoFormatToString(value: VideoFormat?): String? = value?.name

    @TypeConverter
    fun stringToVideoFormat(value: String?): VideoFormat? = value?.let { VideoFormat.valueOf(it) }
}
