package com.purepdf.app.pdf

import com.purepdf.app.domain.model.AcroFormFieldItem
import com.purepdf.app.domain.model.AcroFormFieldType
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Interactive AcroForm Reader, Filler & Flattener.
 */
class PdfFillSignEngine {

    suspend fun readFormFields(
        file: File,
        password: String = ""
    ): List<AcroFormFieldItem> = withContext(Dispatchers.IO) {
        loadDoc(file, password).use { doc ->
            val form = doc.documentCatalog.acroForm ?: return@withContext emptyList()
            val items = mutableListOf<AcroFormFieldItem>()
            for (field in form.fieldTree) {
                val pageIdx = field.widgets.firstOrNull()?.page?.let { p ->
                    doc.pages.indexOf(p).coerceAtLeast(0)
                } ?: 0
                val label = field.alternateFieldName?.takeIf { it.isNotBlank() }
                    ?: field.partialName
                    ?: field.fullyQualifiedName

                when (field) {
                    is PDTextField -> items += AcroFormFieldItem(
                        name = field.fullyQualifiedName,
                        label = label,
                        type = AcroFormFieldType.TEXT,
                        value = field.value ?: "",
                        isReadOnly = field.isReadOnly,
                        pageIndex = pageIdx
                    )
                    is PDCheckBox -> items += AcroFormFieldItem(
                        name = field.fullyQualifiedName,
                        label = label,
                        type = AcroFormFieldType.CHECKBOX,
                        isChecked = field.isChecked,
                        isReadOnly = field.isReadOnly,
                        pageIndex = pageIdx
                    )
                    is PDRadioButton -> items += AcroFormFieldItem(
                        name = field.fullyQualifiedName,
                        label = label,
                        type = AcroFormFieldType.RADIO,
                        value = field.value ?: "",
                        options = field.onValues.toList(),
                        isReadOnly = field.isReadOnly,
                        pageIndex = pageIdx
                    )
                    is PDChoice -> items += AcroFormFieldItem(
                        name = field.fullyQualifiedName,
                        label = label,
                        type = AcroFormFieldType.DROPDOWN,
                        value = field.value.firstOrNull() ?: "",
                        options = field.options ?: emptyList(),
                        isReadOnly = field.isReadOnly,
                        pageIndex = pageIdx
                    )
                    is PDSignatureField -> items += AcroFormFieldItem(
                        name = field.fullyQualifiedName,
                        label = label,
                        type = AcroFormFieldType.SIGNATURE,
                        value = if (field.signature != null) "Signed" else "Unsigned",
                        isReadOnly = field.isReadOnly,
                        pageIndex = pageIdx
                    )
                }
            }
            items
        }
    }

    suspend fun saveFormFields(
        inputFile: File,
        outputFile: File,
        updatedFields: List<AcroFormFieldItem>,
        flattenAfterSave: Boolean = false,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        loadDoc(inputFile, password).use { doc ->
            val form = doc.documentCatalog.acroForm
            if (form != null) {
                if (form.defaultResources == null) {
                    val res = PDResources()
                    res.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
                    form.defaultResources = res
                }
                if (form.defaultAppearance.isNullOrBlank()) {
                    form.defaultAppearance = "/Helv 11 Tf 0 g"
                }

                for (item in updatedFields) {
                    if (item.isReadOnly) continue
                    val field = form.getField(item.name) ?: continue
                    try {
                        when (field) {
                            is PDTextField -> field.value = item.value
                            is PDCheckBox -> if (item.isChecked) field.check() else field.unCheck()
                            is PDRadioButton -> if (item.value.isNotBlank()) field.value = item.value
                            is PDChoice -> if (item.value.isNotBlank()) field.setValue(item.value)
                        }
                    } catch (_: Exception) {
                        // Skip malformed field appearances gracefully
                    }
                }
                form.needAppearances = true
                if (flattenAfterSave) {
                    try {
                        form.flatten()
                    } catch (_: Exception) {
                        // Fallback if font missing for a custom field
                    }
                }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    private fun loadDoc(file: File, password: String): PDDocument =
        if (password.isEmpty()) PDDocument.load(file) else PDDocument.load(file, password)
}
