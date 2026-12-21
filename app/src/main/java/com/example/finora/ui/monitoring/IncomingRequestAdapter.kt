package com.example.finora.ui.monitoring

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.data.model.LinkRequest
import com.example.finora.databinding.ItemIncomingRequestBinding
import java.util.Locale

class IncomingRequestAdapter(
    private val onAccept: (LinkRequest) -> Unit,
    private val onDecline: (LinkRequest) -> Unit
) : ListAdapter<LinkRequest, IncomingRequestAdapter.ViewHolder>(DiffCallback) {

    inner class ViewHolder(
        private val binding: ItemIncomingRequestBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(request: LinkRequest) {
            binding.tvName.text = request.providerName

            binding.tvRelationship.text =
                "Wants to link as: ${request.relationship}"

            binding.tvProfileInitial.text = request.providerName
                .trim()
                .firstOrNull()
                ?.uppercaseChar()
                ?.toString()
                ?: "?"

            binding.btnAccept.setOnClickListener {
                onAccept(request)
            }

            binding.btnDecline.setOnClickListener {
                onDecline(request)
            }
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): ViewHolder {
        val binding = ItemIncomingRequestBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )

        return ViewHolder(binding)
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int
    ) {
        holder.bind(getItem(position))
    }

    private object DiffCallback : DiffUtil.ItemCallback<LinkRequest>() {

        override fun areItemsTheSame(
            oldItem: LinkRequest,
            newItem: LinkRequest
        ): Boolean {
            return oldItem.requestId == newItem.requestId
        }

        override fun areContentsTheSame(
            oldItem: LinkRequest,
            newItem: LinkRequest
        ): Boolean {
            return oldItem == newItem
        }
    }
}