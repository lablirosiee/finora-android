package com.example.finora.ui.monitoring

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.data.model.LinkedAccount
import com.example.finora.databinding.ItemConnectedProviderBinding

class ConnectedProviderAdapter(
    private val onUnlink: (LinkedAccount) -> Unit
) : ListAdapter<LinkedAccount, ConnectedProviderAdapter.ViewHolder>(DiffCallback) {

    inner class ViewHolder(private val binding: ItemConnectedProviderBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(account: LinkedAccount) {
            binding.tvName.text = account.providerName
            binding.tvRelationship.text = account.relationship
            binding.tvProfileInitial.text = account.providerName.take(1).uppercase()
            binding.btnUnlink.setOnClickListener { onUnlink(account) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemConnectedProviderBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    object DiffCallback : DiffUtil.ItemCallback<LinkedAccount>() {
        override fun areItemsTheSame(oldItem: LinkedAccount, newItem: LinkedAccount) = 
            oldItem.providerId == newItem.providerId && oldItem.studentId == newItem.studentId
        override fun areContentsTheSame(oldItem: LinkedAccount, newItem: LinkedAccount) = oldItem == newItem
    }
}
