package dev.legendsayantan.extendroid.adapters

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import dev.legendsayantan.extendroid.R
import dev.legendsayantan.extendroid.model.AppItem

/**
 * Vertical icon strip adapter for the HyperOS style side panel.
 *
 * @author legendsayantan
 */
class SideAppAdapter(
    private val context: Context,
    private val getItems: () -> List<AppItem>,
    private val isRunning: (String) -> Boolean,
    private val onAppClick: (String) -> Unit,
    private val onAppLongClick: (String) -> Unit = {}
) : RecyclerView.Adapter<SideAppAdapter.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.layout_item_side_app, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = getItems().size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItems()[position]
        holder.bind(item, isRunning(item.packageName), onAppClick, onAppLongClick)
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val logoImageView: ImageView = itemView.findViewById(R.id.logo)
        private val runningIndicator: ImageView = itemView.findViewById(R.id.runningDot)

        fun bind(
            item: AppItem,
            running: Boolean,
            onAppClick: (String) -> Unit,
            onAppLongClick: (String) -> Unit
        ) {
            logoImageView.setImageDrawable(item.image)
            logoImageView.contentDescription = item.appName
            runningIndicator.visibility = if (running) View.VISIBLE else View.GONE

            itemView.setOnClickListener { onAppClick(item.packageName) }
            itemView.setOnLongClickListener {
                onAppLongClick(item.packageName)
                true
            }
        }
    }
}
