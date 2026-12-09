package ru.urfu.alphamatcher.matching;

/** Optional acceptance timing; never participates in business state or decisions. */
final class BulkPhaseTiming {
    private static final boolean ENABLED = Boolean.getBoolean("alpha.qa.bulk-timing");
    private static final System.Logger LOG = System.getLogger(BulkPhaseTiming.class.getName());

    private BulkPhaseTiming() { }

    static long now() { return ENABLED ? System.nanoTime() : 0; }

    static void mark(String phase, String job, long nanos) {
        if (ENABLED) LOG.log(System.Logger.Level.INFO,
                "QA_BULK_TIMING phase=" + phase + " job=" + job + " nanos=" + nanos);
    }
}
