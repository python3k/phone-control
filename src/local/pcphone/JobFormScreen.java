package local.pcphone;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class JobFormScreen {

    private static final DateTimeFormatter DATE_SHOWN = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);
    private static final String[] KIND_LABELS = {"Once", "Daily", "Days of week", "Monthly", "Advanced (cron)"};
    private static final int PREVIEW_COUNT = 3;

    private final ScheduledJobsActivity activity;
    private final JobViews views;
    private final ScheduledJob job;
    private final ZoneId zone;
    private ScheduleKind kind;
    private LocalDate date;
    private LocalTime time;
    private int days;

    private EditText title;
    private AutoCompleteTextView session;
    private EditText prompt;
    private final List<TextView> kindPills = new ArrayList<>();
    private final List<TextView> dayChips = new ArrayList<>();
    private TextView dateLabel;
    private TextView dateButton;
    private TextView timeButton;
    private View dateTimeRow;
    private View daysRow;
    private View monthlyRow;
    private View cronRow;
    private EditText dayOfMonth;
    private EditText cron;
    private TextView preview;
    private TextView problem;

    JobFormScreen(ScheduledJobsActivity activity, JobViews views, ScheduledJob job) {
        this.activity = activity;
        this.views = views;
        this.job = job;
        zone = job == null ? ZoneId.systemDefault() : job.rule.zone;
        if (job == null) {
            kind = ScheduleKind.ONCE;
            date = LocalDate.now(zone);
            time = LocalTime.now(zone).plusHours(1).withMinute(0).withSecond(0).withNano(0);
            days = WeekDays.MONDAY_TO_FRIDAY;
        } else {
            kind = job.rule.kind;
            date = job.rule.atDate;
            time = job.rule.atTime;
            days = job.rule.daysOfWeek == 0 ? WeekDays.MONDAY_TO_FRIDAY : job.rule.daysOfWeek;
        }
    }

    View view() {
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(views.topBar(job == null ? "New scheduled job" : "Edit job", view -> activity.onBackPressed(), null));
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(views.dp(16), 0, views.dp(16), views.dp(32));

        form.addView(views.label("Title"));
        title = field(job == null ? "" : job.title, "Short name shown in the notification", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        form.addView(title);

        form.addView(views.label("Target session"));
        form.addView(sessionField());

        form.addView(views.label("Prompt"));
        prompt = field(job == null ? "" : job.prompt, "What the session receives when you tap Execute",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        prompt.setMinLines(5);
        prompt.setGravity(Gravity.TOP | Gravity.START);
        form.addView(prompt);

        form.addView(views.label("Repeat"));
        form.addView(kindRow());
        dateTimeRow = dateTimeRow();
        form.addView(dateTimeRow);
        daysRow = daysRow();
        form.addView(daysRow);
        monthlyRow = monthlyRow();
        form.addView(monthlyRow);
        cronRow = cronRow();
        form.addView(cronRow);

        preview = views.text("", 13, JobViews.HINT);
        preview.setPadding(0, views.dp(12), 0, 0);
        form.addView(preview);
        problem = views.text("", 14, JobViews.ERROR);
        problem.setPadding(0, views.dp(8), 0, 0);
        form.addView(problem);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setPadding(0, views.dp(16), 0, 0);
        buttons.addView(views.button("Save", JobViews.PRIMARY, view -> save()), views.weighted(0));
        if (job != null) {
            buttons.addView(views.button("Delete", JobViews.RED, view -> activity.delete(job)), views.weighted(8));
        }
        form.addView(buttons);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        showKind();
        return page;
    }

    private View sessionField() {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        session = new AutoCompleteTextView(activity);
        style(session, job == null ? "" : job.targetSession, "Session name, as in the menu");
        session.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        session.setThreshold(1);
        session.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_dropdown_item_1line, ScheduledJobsActivity.sessionNames()));
        row.addView(session, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(views.iconButton("\u25BE", "Choose a session", view -> session.showDropDown()), new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
        return row;
    }

    private View kindRow() {
        LinearLayout pills = new LinearLayout(activity);
        for (int i = 0; i < KIND_LABELS.length; i++) {
            ScheduleKind choice = ScheduleKind.values()[i];
            TextView pill = views.text(KIND_LABELS[i], 14, JobViews.TEXT);
            pill.setGravity(Gravity.CENTER);
            pill.setMinHeight(views.dp(48));
            pill.setPadding(views.dp(14), 0, views.dp(14), 0);
            pill.setOnClickListener(view -> {
                kind = choice;
                showKind();
            });
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gap.setMargins(0, 0, views.dp(8), 0);
            pills.addView(pill, gap);
            kindPills.add(pill);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(pills);
        return scroll;
    }

    private View dateTimeRow() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout labels = new LinearLayout(activity);
        dateLabel = views.label("Date");
        labels.addView(dateLabel, views.weighted(0));
        labels.addView(views.label("Time"), views.weighted(8));
        column.addView(labels);
        LinearLayout row = new LinearLayout(activity);
        dateButton = views.button("", JobViews.CARD, view -> pickDate());
        timeButton = views.button("", JobViews.CARD, view -> pickTime());
        row.addView(dateButton, views.weighted(0));
        row.addView(timeButton, views.weighted(8));
        column.addView(row);
        return column;
    }

    private View daysRow() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout heading = new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(views.label("Days"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView weekdays = views.text("Weekdays", 14, JobViews.HINT);
        weekdays.setGravity(Gravity.CENTER);
        weekdays.setMinHeight(views.dp(48));
        weekdays.setPadding(views.dp(12), 0, views.dp(4), 0);
        weekdays.setOnClickListener(view -> {
            days = WeekDays.MONDAY_TO_FRIDAY;
            showDays();
        });
        heading.addView(weekdays);
        column.addView(heading);
        LinearLayout chips = new LinearLayout(activity);
        for (DayOfWeek day : DayOfWeek.values()) {
            TextView chip = views.text(WeekDays.LETTERS[day.getValue() - 1], 15, JobViews.TEXT);
            chip.setGravity(Gravity.CENTER);
            chip.setContentDescription(day.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH));
            chip.setOnClickListener(view -> {
                days ^= WeekDays.bit(day);
                showDays();
            });
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, views.dp(48), 1f);
            cell.setMargins(views.dp(2), 0, views.dp(2), 0);
            chips.addView(chip, cell);
            dayChips.add(chip);
        }
        column.addView(chips);
        return column;
    }

    private View monthlyRow() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(views.label("Day of the month (1 to 31)"));
        int day = job != null && job.rule.dayOfMonth > 0 ? job.rule.dayOfMonth : date.getDayOfMonth();
        dayOfMonth = field(String.valueOf(day), "1 to 31", InputType.TYPE_CLASS_NUMBER);
        dayOfMonth.addTextChangedListener(previewOnChange());
        column.addView(dayOfMonth);
        column.addView(views.text("Days 29 to 31 fall on the last day in shorter months.", 12, JobViews.HINT));
        return column;
    }

    private View cronRow() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(views.label("Cron expression"));
        cron = field(job != null && job.rule.kind == ScheduleKind.CRON ? job.rule.cron : "", "30 8 * * 1-5",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        cron.setTypeface(Typeface.MONOSPACE);
        cron.addTextChangedListener(previewOnChange());
        column.addView(cron);
        column.addView(views.text("minute  hour  day-of-month  month  day-of-week; * any, 1,5 list, 1-5 range, */15 step", 12, JobViews.HINT));
        return column;
    }

    private void showKind() {
        for (int i = 0; i < kindPills.size(); i++) {
            boolean chosen = ScheduleKind.values()[i] == kind;
            kindPills.get(i).setBackground(views.rounded(chosen ? JobViews.PRIMARY : JobViews.CARD, 24));
        }
        dateTimeRow.setVisibility(kind == ScheduleKind.CRON ? View.GONE : View.VISIBLE);
        daysRow.setVisibility(kind == ScheduleKind.WEEKDAYS ? View.VISIBLE : View.GONE);
        monthlyRow.setVisibility(kind == ScheduleKind.MONTHLY ? View.VISIBLE : View.GONE);
        cronRow.setVisibility(kind == ScheduleKind.CRON ? View.VISIBLE : View.GONE);
        dateLabel.setText(kind == ScheduleKind.ONCE ? "Date" : "Starting");
        dateButton.setText(date.format(DATE_SHOWN));
        timeButton.setText(JobTimeText.clock(time));
        showDays();
    }

    private void showDays() {
        for (DayOfWeek day : DayOfWeek.values()) {
            boolean on = WeekDays.has(days, day);
            TextView chip = dayChips.get(day.getValue() - 1);
            android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
            circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            circle.setColor(on ? JobViews.PRIMARY : JobViews.CARD);
            chip.setBackground(circle);
            chip.setTextColor(on ? JobViews.TEXT : JobViews.HINT);
        }
        showPreview();
    }

    private void pickDate() {
        DatePickerDialog picker = new DatePickerDialog(activity, (view, year, month, dayOfMonthPicked) -> {
            date = LocalDate.of(year, month + 1, dayOfMonthPicked);
            showKind();
        }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        picker.show();
    }

    private void pickTime() {
        new TimePickerDialog(activity, (view, hour, minute) -> {
            time = LocalTime.of(hour, minute);
            showKind();
        }, time.getHour(), time.getMinute(), DateFormat.is24HourFormat(activity)).show();
    }

    private JobRule rule() {
        switch (kind) {
            case ONCE:
                return JobRule.once(date, time, zone);
            case MONTHLY:
                int day;
                try {
                    day = Integer.parseInt(dayOfMonth.getText().toString().trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("the day of the month must be 1 to 31");
                }
                return new JobRule(kind, date, time, 0, day, "", zone);
            case CRON:
                LocalDate start = job != null && job.rule.kind == ScheduleKind.CRON ? job.rule.atDate : LocalDate.now(zone);
                return new JobRule(kind, start, LocalTime.MIDNIGHT, 0, 0, cron.getText().toString(), zone);
            default:
                return new JobRule(kind, date, time, kind == ScheduleKind.WEEKDAYS ? days : 0, 0, "", zone);
        }
    }

    private void showPreview() {
        if (preview == null) {
            return;
        }
        long now = System.currentTimeMillis();
        try {
            List<Long> next = rule().nextDueTimes(now, PREVIEW_COUNT);
            if (next.isEmpty()) {
                preview.setText(kind == ScheduleKind.ONCE ? "That time has already passed." : "This rule never comes round.");
                preview.setTextColor(JobViews.ERROR);
                return;
            }
            List<String> shown = new ArrayList<>();
            for (long at : next) {
                shown.add(JobTimeText.shown(at, zone, now));
            }
            preview.setText("Next: " + String.join(", ", shown) + (kind == ScheduleKind.ONCE ? "" : ", ..."));
            preview.setTextColor(JobViews.HINT);
        } catch (IllegalArgumentException e) {
            preview.setText(e.getMessage());
            preview.setTextColor(JobViews.ERROR);
        }
    }

    private void save() {
        String titleText = title.getText().toString();
        String sessionText = session.getText().toString();
        String promptText = prompt.getText().toString();
        try {
            JobRule rule = rule();
            String why = ScheduledJob.problem(titleText, sessionText, promptText);
            if (why == null) {
                why = rule.problemAt(System.currentTimeMillis());
            }
            if (why != null) {
                problem.setText(why);
                return;
            }
            problem.setText("");
            activity.save(job, titleText, sessionText, promptText, rule);
        } catch (IllegalArgumentException e) {
            problem.setText(e.getMessage());
        }
    }

    private EditText field(String value, String hint, int inputType) {
        EditText field = new EditText(activity);
        field.setInputType(inputType);
        style(field, value, hint);
        return field;
    }

    private void style(EditText field, String value, String hint) {
        field.setText(value);
        field.setHint(hint);
        field.setTextColor(JobViews.TEXT);
        field.setHintTextColor(JobViews.HINT);
        field.setTextSize(16);
        field.setMinHeight(views.dp(48));
        field.setPadding(views.dp(14), views.dp(10), views.dp(14), views.dp(10));
        field.setBackground(views.rounded(JobViews.CARD, 12));
    }

    private TextWatcher previewOnChange() {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                showPreview();
            }
        };
    }
}
