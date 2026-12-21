package com.example.finora.ui.monitoring

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.data.model.User
import com.example.finora.databinding.ItemStudentSearchBinding

class StudentSearchAdapter(
    private val onSendRequest: (User) -> Unit
) : ListAdapter<User, StudentSearchAdapter.ViewHolder>(DiffCallback) {

    inner class ViewHolder(private val binding: ItemStudentSearchBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(user: User) {
            binding.tvName.text = user.name
            binding.tvRole.text = user.role
            binding.tvProfileInitial.text = user.name.take(1).uppercase()
            binding.btnSendRequest.setOnClickListener { onSendRequest(user) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemStudentSearchBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    object DiffCallback : DiffUtil.ItemCallback<User>() {
        override fun areItemsTheSame(oldItem: User, newItem: User) = oldItem.uid == newItem.uid
        override fun areContentsTheSame(oldItem: User, newItem: User) = oldItem == newItem
    }
}
