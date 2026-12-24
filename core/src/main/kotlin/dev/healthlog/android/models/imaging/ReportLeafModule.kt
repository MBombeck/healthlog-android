package dev.healthlog.android.models.imaging

import dev.healthlog.android.models.ModuleKey

/** Parts of a doctor report that belong to an area. With the area off they are not offered. */
object ReportLeafModule {
    /** `ImagingModule.reportLeaf` */
    private const val imagingLeaf = "IMAGING_EXAMS"

    fun isShown(leaf: String, modules: Map<String, Boolean>?): Boolean = leaf != imagingLeaf || modules?.get(ModuleKey.imaging.wireKey) != false
}
