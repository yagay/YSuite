package com.explorer.fileexplorer.core.data
import com.explorer.fileexplorer.core.model.RepositoryError
import com.yagay.common.sdk.YCommonAndroid
class DiagnosticLog {
    fun log(error: RepositoryError, context: String? = null) {
        YCommonAndroid.get().log(5,"Network repository: "+error.provider+" "+error.operation.name+" "+error.kind.name,null)
    }
    fun log(provider: String, operation: String, error: Throwable, context: String? = null) {
        YCommonAndroid.get().log(5,"Network repository: "+provider+" "+operation+" "+error.javaClass.simpleName,null)
    }
}
