package com.example.finora.ui.analytics

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.databinding.ItemRankingBinding

class RankingAdapter : ListAdapter<AnalyticsViewModel.ProductRank, RankingAdapter.RankingViewHolder>(RankingDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RankingViewHolder {
        val binding = ItemRankingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RankingViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RankingViewHolder, position: Int) {
        holder.bind(getItem(position), position + 1)
    }

    class RankingViewHolder(private val binding: ItemRankingBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: AnalyticsViewModel.ProductRank, rank: Int) {
            binding.tvRank.text = "$rank."
            binding.tvName.text = item.name
            binding.tvValue.text = item.value
        }
    }

    class RankingDiffCallback : DiffUtil.ItemCallback<AnalyticsViewModel.ProductRank>() {
        override fun areItemsTheSame(oldItem: AnalyticsViewModel.ProductRank, newItem: AnalyticsViewModel.ProductRank): Boolean {
            return oldItem.name == newItem.name
        }

        override fun areContentsTheSame(oldItem: AnalyticsViewModel.ProductRank, newItem: AnalyticsViewModel.ProductRank): Boolean {
            return oldItem == newItem
        }
    }
}