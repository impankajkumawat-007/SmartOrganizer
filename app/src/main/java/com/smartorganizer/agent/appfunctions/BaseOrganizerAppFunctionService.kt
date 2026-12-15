package com.smartorganizer.agent.appfunctions

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionElementNotFoundException
import androidx.appfunctions.AppFunctionException
import androidx.appfunctions.AppFunctionNotSupportedException
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import com.smartorganizer.agent.SmartOrganizerApp
import com.smartorganizer.agent.runtime.MissingInboxFolderException
import com.smartorganizer.agent.runtime.ModelNotReadyException
import com.smartorganizer.agent.runtime.OrganizerRuntime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Exposes Smart Organizer to on-device agents. Functions always use the inbox folder
 * the user already selected in the app; they never pick a new folder.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "OrganizerAppFunctionService",
    appFunctionXmlFileName = "organizer_app_function_service",
)
abstract class BaseOrganizerAppFunctionService : AppFunctionService() {
    private val runtime: OrganizerRuntime
        get() = (application as SmartOrganizerApp).runtime

    /**
     * Reports the inbox folder already selected in Smart Organizer, including how many
     * unsorted files are waiting, whether the on-device model is ready, and the category
     * folders files can be moved into.
     *
     * Call this first. Use [scanInbox] to list the pending files, then [organizeInbox]
     * to classify and move them. This does not choose a folder and does not move files.
     *
     * @return Status of the already selected inbox, or a message telling the user to
     * pick a folder in the app if none is selected.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getInboxStatus(): InboxStatus = withContext(Dispatchers.IO) {
        runOrganizerFunction { runtime.getInboxStatus().toInboxStatus() }
    }

    /**
     * Scans the inbox folder already selected in Smart Organizer and lists unsorted files
     * sitting in that folder. Category subfolders such as Grocery or Resume are skipped.
     *
     * Does not move files. The user must already have chosen the inbox with Choose folder
     * in the app. If no folder is selected, the user needs to open Smart Organizer first.
     *
     * @return The selected folder name and the unsorted files found there.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun scanInbox(): InboxStatus = withContext(Dispatchers.IO) {
        runOrganizerFunction { runtime.scanSelectedInbox().toInboxStatus() }
    }

    /**
     * Scans the already selected inbox folder, classifies each unsorted file with the
     * on-device model, and moves it into a category folder under that inbox.
     *
     * Uses the folder the user already picked in Smart Organizer. Does not ask the user
     * to pick a new folder. Requires the on-device model to be downloaded in the app.
     * Files already inside category subfolders are left alone.
     *
     * @param maxFiles Maximum number of pending files to organize in this call.
     * Pass 0 to organize every unsorted file in the inbox.
     * @return Which files were moved, which failed, and how many are still waiting.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun organizeInbox(maxFiles: Int = 0): OrganizeInboxResult = withContext(Dispatchers.IO) {
        runOrganizerFunction {
            runtime.organizeSelectedInbox(maxFiles = maxFiles.coerceAtLeast(0)).toResult()
        }
    }

    private suspend fun <T> runOrganizerFunction(block: suspend () -> T): T {
        return try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: AppFunctionException) {
            throw error
        } catch (error: MissingInboxFolderException) {
            throw AppFunctionElementNotFoundException(
                error.message ?: "No inbox folder is selected. Open Smart Organizer and choose a folder first.",
            )
        } catch (error: ModelNotReadyException) {
            throw AppFunctionNotSupportedException(
                error.message
                    ?: "The on-device model is not downloaded yet. Open Smart Organizer and download it first.",
            )
        } catch (error: Exception) {
            throw AppFunctionAppUnknownException(
                error.message ?: "Smart Organizer could not complete that request.",
            )
        }
    }
}
