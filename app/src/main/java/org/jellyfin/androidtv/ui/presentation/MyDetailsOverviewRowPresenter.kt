package org.jellyfin.androidtv.ui.presentation

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.ImageView
import androidx.constraintlayout.widget.ConstraintSet
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.model.api.BaseItemDto
import androidx.core.view.isVisible
import androidx.leanback.widget.RowPresenter
import org.jellyfin.androidtv.ui.DetailRowView
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.util.InfoLayoutHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.sdk.model.api.BaseItemKind

class MyDetailsOverviewRowPresenter(
	private val markdownRenderer: MarkdownRenderer,
) : RowPresenter() {
	class ViewHolder(
		private val detailRowView: DetailRowView,
		private val markdownRenderer: MarkdownRenderer,
	) : RowPresenter.ViewHolder(detailRowView) {
		private val binding get() = detailRowView.binding
		private val originalConstraints = ConstraintSet().apply { clone(binding.fdLayout) }
		private val originalTitleTypeface = binding.fdTitle.typeface
		private var cinema = false
		private var cinemaContext = ""
		private var cinemaEnd = ""
		private var cinemaState = ""

		private fun configureCinema(enabled: Boolean) {
			cinema = enabled
			originalConstraints.applyTo(binding.fdLayout)
			if (enabled) {
				ConstraintSet().apply {
					clone(binding.fdLayout)
					setGuidelineBegin(R.id.guide_top, 158.dp(view.context))
					setGuidelinePercent(R.id.guide_main_start, 0.05f)
					setGuidelinePercent(R.id.guide_main_end, 0.70f)
					setGuidelinePercent(R.id.guide_right_start, 0.74f)
					setGuidelinePercent(R.id.guide_right_end, 0.95f)
					clear(R.id.fdArtwork, ConstraintSet.TOP)
					connect(R.id.fdArtwork, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP, 60.dp(view.context))
					applyTo(binding.fdLayout)
				}
				detailRowView.background = GradientDrawable(
					GradientDrawable.Orientation.LEFT_RIGHT,
					intArrayOf(0xED09090B.toInt(), 0xCC09090B.toInt(), 0x3509090B),
				)
			} else detailRowView.background = null
			listOf(binding.infoTitle1, binding.infoTitle2, binding.infoTitle3,
				binding.infoValue1, binding.infoValue2, binding.infoValue3).forEach { it.isVisible = !enabled }
			binding.fdTitle.typeface = if (enabled) Typeface.create("sans-serif-medium", Typeface.BOLD) else originalTitleTypeface
			binding.fdTitle.textSize = if (enabled) 36f else 30f
			binding.fdGenreRow.maxLines = if (enabled) 1 else Int.MAX_VALUE
			binding.fdGenreRow.isVisible = true
			binding.fdSummaryText.maxLines = if (enabled) 5 else 6
			binding.mainImage.layoutParams = binding.mainImage.layoutParams.apply {
				width = if (enabled) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
				height = if (enabled) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
			}
			binding.mainImage.scaleType = if (enabled) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_INSIDE
			binding.fdCinemaMeta.isVisible = enabled
		}

		private fun renderCinemaMeta() {
			binding.fdCinemaMeta.text = listOf(cinemaContext, cinemaEnd, cinemaState)
				.filter { it.isNotBlank() }.joinToString("  ·  ")
			binding.fdCinemaMeta.isVisible = cinema && binding.fdCinemaMeta.text.isNotEmpty()
		}

		fun updateCinemaPlayback(item: BaseItemDto) {
			if (!cinema) return
			val userData = item.userData
			val percent = userData?.playedPercentage?.toDouble()
			cinemaState = when {
				userData?.played == true -> "Watched"
				percent != null && percent > 0 && percent < 100 -> "${percent.toInt().coerceAtLeast(1)}% watched"
				userData?.played == false -> "Not marked watched"
				else -> ""
			}
			renderCinemaMeta()
		}

		fun setItem(row: MyDetailsOverviewRow) {
			configureCinema(row.item.type in setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE))
			setTitle(row.item.name)

			InfoLayoutHelper.addInfoRow(view.context, row.item, row.item.mediaSources?.getOrNull(row.selectedMediaSourceIndex), binding.fdMainInfoRow, false)
			binding.fdGenreRow.text = row.item.genres?.joinToString(" / ")

			binding.infoTitle1.text = row.infoItem1?.label
			binding.infoValue1.text = row.infoItem1?.value

			binding.infoTitle2.text = row.infoItem2?.label
			binding.infoValue2.text = row.infoItem2?.value

			binding.infoTitle3.text = row.infoItem3?.label
			binding.infoValue3.text = row.infoItem3?.value
			cinemaContext = listOfNotNull(row.infoItem1?.takeIf { it.value.isNotBlank() }?.let { "${it.label}: ${it.value}" }, row.infoItem2?.value?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
			cinemaEnd = listOfNotNull(row.infoItem3?.label, row.infoItem3?.value).joinToString(" ").trim()
			updateCinemaPlayback(row.item)

			binding.mainImage.load(row.imageDrawable, null, null, 1.0, 0)

			setSummary(row.summary)

			if (row.item.type == BaseItemKind.PERSON) {
				binding.fdSummaryText.maxLines = 9
				binding.fdGenreRow.isVisible = false
			}

			binding.fdButtonRow.removeAllViews()
			for (button in row.actions) {
				val parent = button.parent
				if (parent is ViewGroup) parent.removeView(button)

				binding.fdButtonRow.addView(button)
			}
		}

		fun setTitle(title: String?) {
			binding.fdTitle.text = title
		}

		fun setSummary(summary: String?) {
			binding.fdSummaryText.text = summary?.let { markdownRenderer.toMarkdownSpanned(it) }
		}

		fun setInfoValue3(text: String?) {
			binding.infoValue3.text = text
			if (cinema) {
				cinemaEnd = listOfNotNull(binding.infoTitle3.text?.toString(), text).joinToString(" ").trim()
				renderCinemaMeta()
			}
		}
	}

	var viewHolder: ViewHolder? = null
		private set

	init {
		syncActivatePolicy = SYNC_ACTIVATED_CUSTOM
	}

	override fun createRowViewHolder(parent: ViewGroup): ViewHolder {
		val view = DetailRowView(parent.context)
		viewHolder = ViewHolder(view, markdownRenderer)
		return viewHolder!!
	}

	override fun onBindRowViewHolder(viewHolder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(viewHolder, item)
		if (item !is MyDetailsOverviewRow) return
		if (viewHolder !is ViewHolder) return

		viewHolder.setItem(item)
	}

	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit
}
