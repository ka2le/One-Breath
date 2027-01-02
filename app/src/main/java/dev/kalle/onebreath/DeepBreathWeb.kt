package dev.kalle.onebreath

// Complete 44.1 kHz PCM and timings from the approved web reading (34a33f8).
internal object DeepBreathWeb {
    val sections = listOf(
        StudioSection("D01", 0L, 308700L, listOf(
            MixSpan("studio/deep-breath-b-D01-1", 0L, 208896L),
            MixSpan("studio/deep-breath-web-006", 268012L, 217088L),
        )),
        StudioSection("D02", 1963336L, 0L, listOf(
            MixSpan("studio/deep-breath-web-018", 0L, 239616L),
            MixSpan("studio/deep-breath-web-023", 239616L, 108544L),
            MixSpan("studio/deep-breath-web-031", 573300L, 419840L),
            MixSpan("studio/deep-breath-web-045", 1190700L, 241664L),
        )),
        StudioSection("D03", 2010440L, 0L, listOf(
            MixSpan("studio/deep-breath-web-095", 0L, 391168L),
            MixSpan("studio/deep-breath-web-110", 661500L, 194560L),
        )),
        StudioSection("D04", 2020680L, 0L, listOf(
            MixSpan("studio/deep-breath-web-160", 0L, 458752L),
            MixSpan("studio/deep-breath-web-178", 793800L, 184320L),
        )),
        StudioSection("D05", 1785568L, 0L, listOf(
            MixSpan("studio/deep-breath-web-228", 0L, 382976L),
            MixSpan("studio/deep-breath-a-D05-2", 705600L, 311296L),
        )),
        StudioSection("D06", 706828L, 0L, listOf(
            MixSpan("studio/deep-breath-web-292", 0L, 372736L),
            MixSpan("studio/deep-breath-web-320", 1254736L, 450560L),
            MixSpan("studio/deep-breath-web-332", 1783936L, 124928L),
            MixSpan("studio/deep-breath-web-343", 2269036L, 131072L),
        )),
        StudioSection("D07", 1500764L, 0L, listOf(
            MixSpan("studio/deep-breath-web-362", 0L, 454656L),
            MixSpan("studio/deep-breath-web-381", 837900L, 219136L),
        )),
        StudioSection("D08", 1412564L, 0L, listOf(
            MixSpan("studio/deep-breath-web-420", 0L, 518144L),
            MixSpan("studio/deep-breath-a-D08-2", 705600L, 219136L),
        )),
        StudioSection("D09", 1609308L, 0L, listOf(
            MixSpan("studio/deep-breath-web-473", 0L, 315392L),
            MixSpan("studio/deep-breath-b-D09-2", 441000L, 110592L),
        )),
        StudioSection("D10", 1604528L, 0L, listOf(
            MixSpan("studio/deep-breath-b-D10-1", 0L, 190464L),
            MixSpan("studio/deep-breath-web-530", 352800L, 368640L),
            MixSpan("studio/deep-breath-web-542", 882000L, 335872L),
        )),
        StudioSection("D11", 0L, 0L, listOf(
            MixSpan("studio/deep-breath-web-586", 0L, 141312L),
            MixSpan("studio/deep-breath-a-D11-2", 308700L, 102400L),
            MixSpan("studio/deep-breath-b-D11-3", 486328L, 131072L),
        )),
    )
}
