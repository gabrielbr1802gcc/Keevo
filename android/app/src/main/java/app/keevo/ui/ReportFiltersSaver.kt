package app.keevo.ui

import android.os.Bundle
import androidx.compose.runtime.saveable.Saver
import app.keevo.core.Filters
import app.keevo.core.Space

/** Screen state only; report filters never replace the persisted history filters. */
val ReportFiltersSaver = Saver<Filters, Bundle>(save = { filters ->
    Bundle().apply {
        putString("space", filters.space?.name)
        putString("from", filters.from); putString("until", filters.until)
        putStringArrayList("categories", ArrayList(filters.categoryIds))
        putStringArrayList("payments", ArrayList(filters.paymentIds))
        putStringArrayList("merchants", ArrayList(filters.merchantIds))
        putStringArrayList("vehicles", ArrayList(filters.vehicleIds))
    }
}, restore = { saved ->
    Filters(space = saved.getString("space")?.let(Space::valueOf), from = saved.getString("from").orEmpty(), until = saved.getString("until").orEmpty(),
        categoryIds = saved.getStringArrayList("categories").orEmpty().toSet(), paymentIds = saved.getStringArrayList("payments").orEmpty().toSet(),
        merchantIds = saved.getStringArrayList("merchants").orEmpty().toSet(), vehicleIds = saved.getStringArrayList("vehicles").orEmpty().toSet())
})
