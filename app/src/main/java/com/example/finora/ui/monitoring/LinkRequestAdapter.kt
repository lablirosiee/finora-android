package com.example.finora.ui.monitoring

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.data.model.LinkRequest
import com.example.finora.databinding.ItemLinkRequestBinding

class LinkRequestAdapter(
    private val onAction: (LinkRequest) -> Unit
) : ListAdapter<LinkRequest, LinkRequestAdapter.ViewHolder>(DiffCallback) {

    inner class ViewHolder(private val binding: ItemLinkRequestBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(request: LinkRequest) {
            binding.tvName.text = request.studentName
            binding.tvRelationship.text = request.relationship
            binding.tvProfileInitial.text = request.studentName.take(1).uppercase()
            binding.btnAction.setOnClickListener { onAction(request) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemLinkRequestBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    object DiffCallback : DiffUtil.ItemCallback<LinkRequest>() {
        override fun areItemsTheSame(oldItem: LinkRequest, newItem: LinkRequest) = oldItem.requestId == newItem.requestId
        override fun areContentsTheSame(oldItem: LinkRequest, newItem: LinkRequest) = oldItem == newItem
    }
}
