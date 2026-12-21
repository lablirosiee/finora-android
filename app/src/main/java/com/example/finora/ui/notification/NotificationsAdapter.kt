package com.example.finora.ui.notification

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.R
import com.example.finora.data.model.Notification
import com.example.finora.databinding.ItemNotificationBinding
import com.example.finora.utils.NotificationHelper
import com.google.android.material.color.MaterialColors
import android.text.format.DateUtils

class NotificationsAdapter(
    private val onNotificationClick: (Notification) -> Unit
) : ListAdapter<
        Notification,
        NotificationsAdapter.NotificationViewHolder
        >(DiffCallback) {

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): NotificationViewHolder {

        val binding =
            ItemNotificationBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )

        return NotificationViewHolder(
            binding
        )
    }


    override fun onBindViewHolder(
        holder: NotificationViewHolder,
        position: Int
    ) {

        holder.bind(
            getItem(position)
        )
    }


    inner class NotificationViewHolder(
        private val binding: ItemNotificationBinding
    ) : RecyclerView.ViewHolder(
        binding.root
    ) {

        fun bind(
            notification: Notification
        ) {

            bindNotificationContent(
                notification
            )

            bindReadStatus(
                notification
            )

            bindNotificationIcon(
                notification
            )


            binding.root.setOnClickListener {

                onNotificationClick(
                    notification
                )
            }
        }


        // ========================================================
        // CONTENT
        // ========================================================

        private fun bindNotificationContent(
            notification: Notification
        ) {

            binding.tvNotificationTitle.text =
                notification.title


            binding.tvNotificationMessage.text =
                notification.message


            val createdAtMillis =
                notification
                    .createdAt
                    .toDate()
                    .time


            binding.tvNotificationTime.text =
                DateUtils.getRelativeTimeSpanString(
                    createdAtMillis,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE
                )
        }


        // ========================================================
        // READ / UNREAD
        // ========================================================

        private fun bindReadStatus(
            notification: Notification
        ) {

            val context =
                binding.root.context


            val normalBackground =
                MaterialColors.getColor(
                    binding.root,
                    com.google.android.material.R.attr.colorSurface
                )


            val unreadBackground =
                context.getColor(
                    R.color.notificationUnread
                )


            if (notification.isRead) {

                binding.root.setBackgroundColor(
                    normalBackground
                )


                binding.unreadIndicator.isVisible =
                    false


                binding.tvNotificationTitle.setTypeface(
                    null,
                    Typeface.NORMAL
                )


                binding.tvNotificationMessage.alpha =
                    READ_MESSAGE_ALPHA


                binding.tvNotificationTime.alpha =
                    READ_TIME_ALPHA

            } else {

                binding.root.setBackgroundColor(
                    unreadBackground
                )


                binding.unreadIndicator.isVisible =
                    true


                binding.tvNotificationTitle.setTypeface(
                    null,
                    Typeface.BOLD
                )


                binding.tvNotificationMessage.alpha =
                    UNREAD_ALPHA


                binding.tvNotificationTime.alpha =
                    UNREAD_ALPHA
            }
        }


        // ========================================================
        // ICON
        // ========================================================

        private fun bindNotificationIcon(
            notification: Notification
        ) {

            /*
             * Important:
             * Older Firestore notifications may contain lowercase
             * or differently-cased values.
             *
             * Normalize before matching so:
             *
             * forecast_update
             * FORECAST_UPDATE
             * Forecast_Update
             *
             * all behave the same.
             */
            val type =
                NotificationHelper.normalizeType(
                    notification.type
                )


            val iconResource =
                when (type) {

                    // --------------------------------------------
                    // Link / monitoring
                    // --------------------------------------------

                    NotificationHelper.TYPE_LINK_REQUEST -> {
                        R.drawable.ic_person
                    }


                    NotificationHelper.TYPE_LINK_APPROVED -> {
                        R.drawable.ic_check_circle
                    }


                    NotificationHelper.TYPE_LINK_DECLINED -> {
                        R.drawable.ic_info
                    }


                    NotificationHelper.TYPE_LINK_EXPIRED -> {
                        R.drawable.ic_info
                    }


                    NotificationHelper.TYPE_ACCOUNT_UNLINKED -> {
                        R.drawable.ic_person
                    }


                    // --------------------------------------------
                    // Allowance
                    // --------------------------------------------

                    NotificationHelper.TYPE_ALLOWANCE_LOW,
                    NotificationHelper.TYPE_STUDENT_ALLOWANCE_LOW,
                    NotificationHelper.TYPE_BUDGET_EXCEEDED -> {

                        R.drawable.ic_allowance
                    }


                    // --------------------------------------------
                    // Spending
                    // --------------------------------------------

                    NotificationHelper.TYPE_UNUSUAL_SPENDING,
                    NotificationHelper.TYPE_STUDENT_UNUSUAL_SPENDING -> {

                        R.drawable.ic_chart
                    }


                    // --------------------------------------------
                    // Forecast
                    // --------------------------------------------

                    NotificationHelper.TYPE_FORECAST_UPDATE -> {

                        R.drawable.ic_chart
                    }


                    // --------------------------------------------
                    // Financial risk
                    // --------------------------------------------

                    NotificationHelper.TYPE_FINANCIAL_RISK,
                    NotificationHelper.TYPE_STUDENT_FINANCIAL_RISK -> {

                        R.drawable.ic_info
                    }


                    // --------------------------------------------
                    // Reminders
                    // --------------------------------------------

                    NotificationHelper.TYPE_DAILY_REMINDER,
                    NotificationHelper.TYPE_INACTIVITY_REMINDER -> {

                        R.drawable.ic_finora_logo
                    }


                    // --------------------------------------------
                    // General / unknown
                    // --------------------------------------------

                    else -> {

                        R.drawable.ic_finora_logo
                    }
                }


            binding.ivNotificationIcon.setImageResource(
                iconResource
            )
        }
    }


    // ============================================================
    // DIFF CALLBACK
    // ============================================================

    companion object {

        private const val READ_MESSAGE_ALPHA =
            0.75f

        private const val READ_TIME_ALPHA =
            0.65f

        private const val UNREAD_ALPHA =
            1.0f


        private val DiffCallback =
            object : DiffUtil.ItemCallback<Notification>() {

                override fun areItemsTheSame(
                    oldItem: Notification,
                    newItem: Notification
                ): Boolean {

                    return oldItem.id ==
                            newItem.id
                }


                override fun areContentsTheSame(
                    oldItem: Notification,
                    newItem: Notification
                ): Boolean {

                    return oldItem ==
                            newItem
                }
            }
    }
}