package com.hrm.filemanager.data.model

/**
 * Progress states for asynchronous file operations (copy, move, delete, zip, unzip, scan).
 */
sealed class OperationProgress {

    /**
     * Operation has not started or is in an idle state.
     */
    data object Idle : OperationProgress()

    /**
     * Operation is actively running with progress details.
     *
     * @param currentFile Name or path of file currently being processed
     * @param filesProcessed Count of files completed so far
     * @param totalFiles Total count of files to process
     * @param bytesProcessed Number of bytes transferred or processed
     * @param totalBytes Total number of bytes to transfer or process
     * @param percentage Progress ratio from 0.0f to 1.0f (or 0f to 100f)
     */
    data class Running(
        val currentFile: String,
        val filesProcessed: Int,
        val totalFiles: Int,
        val bytesProcessed: Long = 0L,
        val totalBytes: Long = 0L,
        val percentage: Float = 0f
    ) : OperationProgress() {
        /**
         * Backward-compatible alias for currentFile.
         */
        val currentFileName: String
            get() = currentFile
    }

    /**
     * Operation completed successfully.
     *
     * @param message Summary or status message
     * @param itemsCount Count of items processed
     */
    data class Completed(
        val message: String,
        val itemsCount: Int = 0
    ) : OperationProgress()

    /**
     * Operation encountered an error.
     *
     * @param message Human-readable error description
     * @param throwable Root cause or exception, if any
     */
    data class Error(
        val message: String,
        val throwable: Throwable? = null
    ) : OperationProgress() {
        /**
         * Secondary constructor supporting (throwable, message) order.
         */
        constructor(throwable: Throwable?, message: String) : this(message, throwable)

        /**
         * Alias for throwable.
         */
        val cause: Throwable?
            get() = throwable
    }
}
