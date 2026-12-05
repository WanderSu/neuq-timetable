package com.neuq.tt;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.TimeZone;

/**
 * 把课表与考试写进系统日历。
 *
 * <p>事件由 H5 算好（哪个日期、几点到几点），这里只负责插日历：课程提前 10 分钟、
 * 考试提前 60 分钟提醒。写入前先删掉上一次由本 App 写的同类事件（课程录 {@code NEUQ-TT|C|}、考试录
 * {@code NEUQ-TT|E|} 开头），所以课程与考试互不覆盖，各自重复点是「覆盖」。
 */
final class CalendarExport {

    /* 课程与考试分开记前缀：两次写入互不覆盖，只替换各自上一次的那批 */
    static final String TAG_PREFIX = "NEUQ-TT|";
    static final String TAG_COURSE = TAG_PREFIX + "C|";
    static final String TAG_EXAM = TAG_PREFIX + "E|";

    private CalendarExport() {}

    static JSONObject write(Context ctx, String payload) throws Exception {
        JSONObject in = new JSONObject(payload == null ? "{}" : payload);
        String kind = in.optString("kind", "");
        String tag = "exam".equals(kind) ? TAG_EXAM : TAG_COURSE;
        JSONArray events = in.optJSONArray("events");
        if (events == null || events.length() == 0) {
            JSONObject r = new JSONObject();
            r.put("ok", false);
            r.put("msg", "没有可写入的课程或考试");
            return r;
        }
        if (events.length() > 800) throw new Exception("一次写入的内容太多（" + events.length() + " 条）");

        ContentResolver cr = ctx.getContentResolver();
        long calId = pickCalendar(cr);
        if (calId <= 0) throw new Exception("系统里没有可写的日历，请先在日历 App 里添加一个账户");

        /* 清掉上一次写入的，避免同一门课写两遍 */
        int removed = cr.delete(CalendarContract.Events.CONTENT_URI,
            CalendarContract.Events.DESCRIPTION + " LIKE ?",
            new String[]{tag + "%"});

        String tz = TimeZone.getDefault().getID();
        int written = 0;
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e == null) continue;
            long st = e.optLong("startMs", 0);
            long en = e.optLong("endMs", 0);
            if (st <= 0 || en <= st) continue;
            String title = e.optString("title", "课程");
            String loc = e.optString("loc", "");
            int minutes = e.optInt("alarm", 10);

            ContentValues v = new ContentValues();
            v.put(CalendarContract.Events.CALENDAR_ID, calId);
            v.put(CalendarContract.Events.TITLE, title);
            v.put(CalendarContract.Events.DESCRIPTION, tag + e.optString("desc", ""));
            if (loc.length() > 0) v.put(CalendarContract.Events.EVENT_LOCATION, loc);
            v.put(CalendarContract.Events.DTSTART, st);
            v.put(CalendarContract.Events.DTEND, en);
            v.put(CalendarContract.Events.EVENT_TIMEZONE, tz);
            v.put(CalendarContract.Events.HAS_ALARM, 1);
            v.put(CalendarContract.Events.EVENT_END_TIMEZONE, tz);

            Uri uri = cr.insert(CalendarContract.Events.CONTENT_URI, v);
            if (uri == null) continue;
            written++;

            if (minutes > 0) {
                ContentValues rv = new ContentValues();
                rv.put(CalendarContract.Reminders.EVENT_ID, Long.parseLong(uri.getLastPathSegment()));
                rv.put(CalendarContract.Reminders.MINUTES, minutes);
                rv.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
                try { cr.insert(CalendarContract.Reminders.CONTENT_URI, rv); } catch (Exception ignored) {}
            }
        }

        JSONObject r = new JSONObject();
        r.put("ok", written > 0);
        r.put("count", written);
        r.put("removed", removed);
        r.put("cal", calendarName(cr, calId));
        r.put("kind", kind);
        if (written == 0) r.put("msg", "写入失败，请检查日历存储空间");
        return r;
    }

    /* 挑一个可写日历：优先用户可见、能改的本地日历 */
    private static long pickCalendar(ContentResolver cr) {
        String[] proj = {
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.VISIBLE
        };
        Cursor c = null;
        try {
            c = cr.query(CalendarContract.Calendars.CONTENT_URI, proj, null, null,
                CalendarContract.Calendars.VISIBLE + " DESC");
            if (c == null) return -1;
            while (c.moveToNext()) {
                int level = c.getInt(1);
                if (level >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) return c.getLong(0);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return -1;
    }

    private static String calendarName(ContentResolver cr, long calId) {
        Cursor c = null;
        try {
            Uri u = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendPath(String.valueOf(calId)).build();
            c = cr.query(u, new String[]{CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "系统日历";
    }
}
