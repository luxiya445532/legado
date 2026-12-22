package io.legado.app.ui.about

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.tabs.TabLayoutMediator
import io.legado.app.R
import io.legado.app.base.BaseActivity
import io.legado.app.base.BaseFragment
import io.legado.app.constant.PreferKey
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.ReadRecordAuthors
import io.legado.app.databinding.ActivityReadReportBinding
import io.legado.app.databinding.FragmentReadReportPageBinding
import io.legado.app.databinding.ItemReadReportBookBinding
import io.legado.app.databinding.ItemReadReportEmptyBinding
import io.legado.app.databinding.ItemReadReportSectionBinding
import io.legado.app.databinding.ItemReadReportSummaryBinding
import io.legado.app.help.config.AppConfig
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.glide.OkHttpModelLoader
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.lib.theme.primaryTextColor
import io.legado.app.ui.book.search.SearchActivity
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.applyNavigationBarPadding
import io.legado.app.utils.dpToPx
import io.legado.app.utils.getCompatColor
import io.legado.app.utils.getCompatDrawable
import io.legado.app.utils.getPrefString
import io.legado.app.utils.startActivityForBook
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

class ReadReportActivity : BaseActivity<ActivityReadReportBinding>() {

    override val binding by viewBinding(ActivityReadReportBinding::inflate)

    private val periods = listOf(
        ReadReportPeriod.WEEK,
        ReadReportPeriod.MONTH,
        ReadReportPeriod.YEAR,
    )

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        binding.tabLayout.apply {
            setTabTextColors(primaryTextColor, accentColor)
            setSelectedTabIndicatorColor(accentColor)
        }
        binding.viewPager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = periods.size

            override fun createFragment(position: Int): Fragment {
                return ReadReportPageFragment.newInstance(periods[position])
            }
        }
        TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
            tab.text = when (periods[position]) {
                ReadReportPeriod.WEEK -> getString(R.string.read_report_tab_week)
                ReadReportPeriod.MONTH -> getString(R.string.read_report_tab_month)
                ReadReportPeriod.YEAR -> getString(R.string.read_report_tab_year)
            }
        }.attach()
    }
}

class ReadReportPageFragment : BaseFragment(R.layout.fragment_read_report_page) {

    private val binding by viewBinding(FragmentReadReportPageBinding::bind)
    private var loadJob: Job? = null
    private val adapter by lazy {
        ReportAdapter(
            onBookClick = { bookItem -> openBook(bookItem) },
        )
    }

    private val period: ReadReportPeriod
        get() = arguments?.getString(ARG_PERIOD)
            ?.let { runCatching { ReadReportPeriod.valueOf(it) }.getOrNull() }
            ?: ReadReportPeriod.WEEK

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        binding.recyclerView.adapter = adapter
        binding.recyclerView.applyNavigationBarPadding()
    }

    override fun onResume() {
        super.onResume()
        loadReport()
    }

    private fun loadReport() {
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val data = withContext(IO) {
                val range = ReadReportCalculator.periodDateRange(period)
                val dailyRecords = appDb.readRecordDailyDao.getByDateRange(
                    range.startDate.toString(),
                    range.endDate.toString(),
                )
                val rawSummary = ReadReportCalculator.buildReport(period, dailyRecords)
                val bookshelf = appDb.bookDao.all
                    .sortedBy { it.durChapterTime }
                    .associateBy { it.name to it.author }
                val recordCovers = appDb.readRecordDao.allShow
                    .associateBy({ it.bookName to it.author }, { it.coverUrl })
                val enrichedBooks = rawSummary.books.map { item ->
                    val book = bookshelf[item.bookName to item.author]
                    val cover = book?.getDisplayCover()?.takeIf { it.isNotBlank() }
                        ?: recordCovers[item.bookName to item.author]
                    item.copy(coverUrl = cover)
                }
                val summary = rawSummary.copy(
                    books = enrichedBooks,
                    topTenBooks = if (period == ReadReportPeriod.YEAR) enrichedBooks.take(10) else emptyList(),
                )
                ReportLoadResult(summary, bookshelf)
            }
            if (!isAdded) return@launch
            adapter.submit(buildRows(data.summary), data.bookshelf)
        }
    }

    private fun buildRows(summary: ReadReportSummary): List<ReportRow> {
        val rows = mutableListOf<ReportRow>(ReportRow.Summary(summary))
        if (summary.books.isEmpty()) {
            rows.add(ReportRow.Empty)
            return rows
        }
        val maxBookTime = summary.books.first().readTime.coerceAtLeast(1L)
        if (summary.period == ReadReportPeriod.YEAR) {
            rows.add(
                ReportRow.Section(
                    title = getString(R.string.read_report_top_ten),
                    countText = getString(R.string.read_report_section_count, summary.topTenBooks.size),
                )
            )
            summary.topTenBooks.forEachIndexed { index, book ->
                rows.add(
                    ReportRow.BookItemRow(
                        book = book,
                        totalTime = summary.totalTime,
                        maxBookTime = maxBookTime,
                        rank = index + 1,
                    )
                )
            }
            if (summary.books.size > 10) {
                rows.add(
                    ReportRow.Section(
                        title = getString(R.string.read_report_all_books),
                        countText = getString(R.string.read_report_section_count, summary.books.size),
                    )
                )
                summary.books.forEach { book ->
                    rows.add(
                        ReportRow.BookItemRow(
                            book = book,
                            totalTime = summary.totalTime,
                            maxBookTime = maxBookTime,
                            rank = null,
                        )
                    )
                }
            }
        } else {
            rows.add(
                ReportRow.Section(
                    title = getString(R.string.read_report_all_books),
                    countText = getString(R.string.read_report_section_count, summary.books.size),
                )
            )
            summary.books.forEach { book ->
                rows.add(
                    ReportRow.BookItemRow(
                        book = book,
                        totalTime = summary.totalTime,
                        maxBookTime = maxBookTime,
                        rank = null,
                    )
                )
            }
        }
        return rows
    }

    private fun openBook(item: ReadReportBookItem) {
        viewLifecycleOwner.lifecycleScope.launch {
            val book = withContext(IO) {
                appDb.bookDao.findByName(item.bookName)
                    .filter { it.author == item.author }
                    .maxByOrNull { it.durChapterTime }
            }
            if (!isAdded) return@launch
            if (book == null) {
                SearchActivity.start(requireContext(), item.bookName)
            } else {
                startActivityForBook(book)
            }
        }
    }

    private data class ReportLoadResult(
        val summary: ReadReportSummary,
        val bookshelf: Map<Pair<String, String>, Book>,
    )

    private sealed class ReportRow {
        data class Summary(val summary: ReadReportSummary) : ReportRow()
        data class Section(val title: String, val countText: String) : ReportRow()
        data class BookItemRow(
            val book: ReadReportBookItem,
            val totalTime: Long,
            val maxBookTime: Long,
            val rank: Int?,
        ) : ReportRow()

        data object Empty : ReportRow()
    }

    private inner class ReportAdapter(
        private val onBookClick: (ReadReportBookItem) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var items: List<ReportRow> = emptyList()
        private var bookshelf: Map<Pair<String, String>, Book> = emptyMap()
        private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.getDefault())

        fun submit(newItems: List<ReportRow>, books: Map<Pair<String, String>, Book>) {
            items = newItems
            bookshelf = books
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun getItemViewType(position: Int): Int {
            return when (items[position]) {
                is ReportRow.Summary -> TYPE_SUMMARY
                is ReportRow.Section -> TYPE_SECTION
                is ReportRow.BookItemRow -> TYPE_BOOK
                ReportRow.Empty -> TYPE_EMPTY
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_SUMMARY -> SummaryViewHolder(
                    ItemReadReportSummaryBinding.inflate(inflater, parent, false)
                )

                TYPE_SECTION -> SectionViewHolder(
                    ItemReadReportSectionBinding.inflate(inflater, parent, false)
                )

                TYPE_BOOK -> BookViewHolder(
                    ItemReadReportBookBinding.inflate(inflater, parent, false)
                )

                else -> EmptyViewHolder(
                    ItemReadReportEmptyBinding.inflate(inflater, parent, false)
                )
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = items[position]) {
                is ReportRow.Summary -> (holder as SummaryViewHolder).bind(row.summary)
                is ReportRow.Section -> (holder as SectionViewHolder).bind(row)
                is ReportRow.BookItemRow -> (holder as BookViewHolder).bind(row)
                ReportRow.Empty -> Unit
            }
        }

        private inner class SummaryViewHolder(
            private val itemBinding: ItemReadReportSummaryBinding,
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(summary: ReadReportSummary) {
                val context = itemBinding.root.context
                val background = context.backgroundColor
                itemBinding.cardSummary.setCardBackgroundColor(
                    if (ColorUtils.isColorLight(background)) background
                    else ColorUtils.blendColors(background, Color.WHITE, 0.08f)
                )
                val startText = summary.startDate.format(dateFormatter)
                val endText = summary.endDate.format(dateFormatter)
                itemBinding.tvPeriodRange.text = when (summary.period) {
                    ReadReportPeriod.WEEK -> context.getString(R.string.read_report_range_week, startText, endText)
                    ReadReportPeriod.MONTH -> context.getString(R.string.read_report_range_month, startText, endText)
                    ReadReportPeriod.YEAR -> context.getString(
                        R.string.read_report_range_year,
                        summary.endDate.year,
                        startText,
                        endText,
                    )
                }
                val useDays = AppConfig.readRecordUseDays
                val showSeconds = AppConfig.readRecordShowSeconds
                itemBinding.tvTotalTime.text = formatDuring(summary.totalTime, useDays, showSeconds)
                itemBinding.tvTotalTime.setTextColor(context.accentColor)
                itemBinding.tvReadingDays.text = context.getString(R.string.read_report_days_unit, summary.readingDays)
                itemBinding.tvDailyAvg.text = formatDuring(summary.dailyAverageTime, useDays, showSeconds)
                itemBinding.tvBookCount.text = context.getString(R.string.read_report_books_unit, summary.books.size)

                val isYear = summary.period == ReadReportPeriod.YEAR
                itemBinding.layoutStreak.isVisible = isYear
                if (isYear) {
                    itemBinding.tvMaxStreak.text = context.getString(R.string.read_report_days_unit, summary.maxStreakDays)
                    itemBinding.tvCurrentStreak.text = context.getString(R.string.read_report_days_unit, summary.currentStreakDays)
                }
            }
        }

        private inner class SectionViewHolder(
            private val itemBinding: ItemReadReportSectionBinding,
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(row: ReportRow.Section) {
                itemBinding.tvSectionTitle.text = row.title
                itemBinding.tvSectionCount.text = row.countText
            }
        }

        private inner class BookViewHolder(
            private val itemBinding: ItemReadReportBookBinding,
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(row: ReportRow.BookItemRow) {
                val context = itemBinding.root.context
                val book = row.book
                itemBinding.tvRank.isVisible = row.rank != null
                if (row.rank != null) {
                    itemBinding.tvRank.text = row.rank.toString()
                    itemBinding.tvRank.setTextColor(
                        if (row.rank <= 3) context.accentColor else context.getCompatColor(R.color.secondaryText)
                    )
                }
                itemBinding.tvBookName.text = book.bookName
                val displayAuthor = ReadRecordAuthors.display(book.author)
                itemBinding.tvAuthor.text = if (ReadRecordAuthors.isCombined(book.author)) {
                    context.getString(R.string.read_record_legacy_authors, displayAuthor)
                } else {
                    displayAuthor.ifBlank { context.getString(R.string.read_record_no_author) }
                }
                itemBinding.tvReadingTime.text = formatDuring(
                    book.readTime,
                    AppConfig.readRecordUseDays,
                    AppConfig.readRecordShowSeconds,
                )
                val sharePercent = if (row.totalTime > 0L) {
                    book.readTime * 100.0 / row.totalTime
                } else {
                    0.0
                }
                itemBinding.tvShare.text = String.format(Locale.getDefault(), "%.1f%%", sharePercent)
                itemBinding.progressShare.progress = ((book.readTime * 1000L) / row.maxBookTime.coerceAtLeast(1L))
                    .toInt()
                    .coerceIn(0, 1000)
                itemBinding.progressShare.progressTintList = ColorStateList.valueOf(context.accentColor)
                loadCover(itemBinding.ivCover, book)
                itemBinding.root.setOnClickListener { onBookClick(book) }
            }

            private fun loadCover(image: ImageView, item: ReadReportBookItem) {
                val context = image.context
                val placeholder = context.getCompatDrawable(R.drawable.read_record_cover_placeholder)
                val fallback = context.getPrefString(
                    if (AppConfig.isNightTheme) PreferKey.readRecordCoverDark else PreferKey.readRecordCover
                )
                val fallbackRequest = ImageLoader.load(context, fallback)
                    .error(placeholder)
                    .transform(CenterCrop(), RoundedCorners(4.dpToPx()))
                val shelfBook = bookshelf[item.bookName to item.author]
                val cover = shelfBook?.getDisplayCover()?.takeIf { it.isNotBlank() } ?: item.coverUrl
                var options = RequestOptions().set(
                    OkHttpModelLoader.loadOnlyWifiOption,
                    AppConfig.loadCoverOnlyWifi,
                )
                shelfBook?.getCoverSourceOrigin()?.let {
                    options = options.set(OkHttpModelLoader.sourceOriginOption, it)
                }
                image.contentDescription = item.bookName
                ImageLoader.load(context, cover)
                    .apply(options)
                    .placeholder(placeholder)
                    .error(
                        ImageLoader.load(context, item.coverUrl)
                            .apply(options)
                            .error(fallbackRequest)
                            .transform(CenterCrop(), RoundedCorners(4.dpToPx()))
                    )
                    .transform(CenterCrop(), RoundedCorners(4.dpToPx()))
                    .into(image)
            }
        }

        private inner class EmptyViewHolder(
            itemBinding: ItemReadReportEmptyBinding,
        ) : RecyclerView.ViewHolder(itemBinding.root)
    }

    companion object {
        private const val ARG_PERIOD = "period"
        private const val TYPE_SUMMARY = 0
        private const val TYPE_SECTION = 1
        private const val TYPE_BOOK = 2
        private const val TYPE_EMPTY = 3

        fun newInstance(period: ReadReportPeriod): ReadReportPageFragment {
            return ReadReportPageFragment().apply {
                arguments = bundleOf(ARG_PERIOD to period.name)
            }
        }
    }
}
