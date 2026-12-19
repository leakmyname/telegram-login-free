package com.tglight.direct;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in channel library. It replaces the self-hosted server that the
 * original app required: channels added here are stored on the device, their
 * messages are synced from the public t.me preview and stay readable offline.
 */
public class LocalStore extends SQLiteOpenHelper implements ChannelSource {
    private static final String DB = "tg_local.db";
    private static final int VER = 1;

    private final Context ctx;

    public LocalStore(Context ctx) {
        super(ctx.getApplicationContext(), DB, null, VER);
        this.ctx = ctx.getApplicationContext();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE channels("
                + "user TEXT PRIMARY KEY, title TEXT, desc TEXT, subs TEXT, avatar TEXT,"
                + "added_at INTEGER, synced_at INTEGER, msg_count INTEGER)");
        db.execSQL("CREATE TABLE messages("
                + "channel TEXT, id INTEGER, text TEXT, date TEXT, views TEXT, photo TEXT,"
                + "video INTEGER, video_url TEXT, video_thumb TEXT, doc_name TEXT, doc_size TEXT,"
                + "doc_url TEXT, PRIMARY KEY(channel, id))");
        db.execSQL("CREATE INDEX idx_msg_channel ON messages(channel, id DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS messages");
        db.execSQL("DROP TABLE IF EXISTS channels");
        onCreate(db);
    }

    @Override
    public String label() {
        return "本机频道库";
    }

    @Override
    public boolean ping() {
        try {
            SQLiteDatabase db = getReadableDatabase();
            db.rawQuery("SELECT 1", null).close();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public List<Channel> channels(String query) {
        List<Channel> out = new ArrayList<>();
        Cursor c = null;
        try {
            SQLiteDatabase db = getReadableDatabase();
            String q = query == null || query.trim().isEmpty() ? null : "%" + query.trim() + "%";
            c = q == null
                    ? db.rawQuery("SELECT user,title,desc,subs,avatar FROM channels ORDER BY added_at DESC", null)
                    : db.rawQuery("SELECT user,title,desc,subs,avatar FROM channels"
                    + " WHERE user LIKE ? OR title LIKE ? ORDER BY added_at DESC", new String[]{q, q});
            while (c.moveToNext()) {
                Channel ch = new Channel();
                ch.user = c.getString(0);
                ch.title = c.getString(1);
                ch.desc = c.getString(2);
                ch.subs = c.getString(3);
                ch.avatar = c.getString(4);
                out.add(ch);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return out;
    }

    @Override
    public Page page(String user, int limit, long before) {
        Page p = new Page();
        try {
            SQLiteDatabase db = getReadableDatabase();
            p.channel = channelOf(user);
            Cursor c = null;
            try {
                if (before > 0) {
                    c = db.rawQuery("SELECT id,text,date,views,photo,video,video_url,video_thumb,"
                                    + "doc_name,doc_size,doc_url FROM messages WHERE channel=? AND id<?"
                                    + " ORDER BY id DESC LIMIT ?",
                            new String[]{user, String.valueOf(before), String.valueOf(limit)});
                } else {
                    c = db.rawQuery("SELECT id,text,date,views,photo,video,video_url,video_thumb,"
                                    + "doc_name,doc_size,doc_url FROM messages WHERE channel=?"
                                    + " ORDER BY id DESC LIMIT ?",
                            new String[]{user, String.valueOf(limit)});
                }
                while (c.moveToNext()) {
                    Msg m = new Msg();
                    m.id = c.getLong(0);
                    m.text = TgParser.nz(c.getString(1));
                    m.date = TgParser.nz(c.getString(2));
                    m.views = TgParser.nz(c.getString(3));
                    m.photo = TgParser.nz(c.getString(4));
                    m.video = c.getInt(5) != 0;
                    m.videoUrl = TgParser.nz(c.getString(6));
                    m.videoThumb = TgParser.nz(c.getString(7));
                    m.docName = TgParser.nz(c.getString(8));
                    m.docSize = TgParser.nz(c.getString(9));
                    m.docUrl = TgParser.nz(c.getString(10));
                    m.single = user + "/" + m.id;
                    p.messages.add(m);
                }
            } finally {
                if (c != null) {
                    c.close();
                }
            }
            if (!p.messages.isEmpty()) {
                p.hasMore = p.messages.size() >= limit;
            }
        } catch (Throwable ignored) {
        }
        return p;
    }

    /** Adds or refreshes a channel and stores the given messages. */
    public void save(Channel ch, List<Msg> msgs) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                ContentValues cv = new ContentValues();
                cv.put("user", ch.user);
                cv.put("title", TgParser.nz(ch.title));
                cv.put("desc", TgParser.nz(ch.desc));
                cv.put("subs", TgParser.nz(ch.subs));
                cv.put("avatar", TgParser.nz(ch.avatar));
                cv.put("added_at", System.currentTimeMillis());
                cv.put("synced_at", System.currentTimeMillis());
                cv.put("msg_count", msgs == null ? 0 : msgs.size());
                db.insertWithOnConflict("channels", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                if (msgs != null) {
                    for (Msg m : msgs) {
                        ContentValues mv = new ContentValues();
                        mv.put("channel", ch.user);
                        mv.put("id", m.id);
                        mv.put("text", TgParser.nz(m.text));
                        mv.put("date", TgParser.nz(m.date));
                        mv.put("views", TgParser.nz(m.views));
                        mv.put("photo", TgParser.nz(m.photo));
                        mv.put("video", m.video ? 1 : 0);
                        mv.put("video_url", TgParser.nz(m.videoUrl));
                        mv.put("video_thumb", TgParser.nz(m.videoThumb));
                        mv.put("doc_name", TgParser.nz(m.docName));
                        mv.put("doc_size", TgParser.nz(m.docSize));
                        mv.put("doc_url", TgParser.nz(m.docUrl));
                        db.insertWithOnConflict("messages", null, mv, SQLiteDatabase.CONFLICT_REPLACE);
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Updates channel metadata only, keeping the stored messages. */
    public void touch(Channel ch) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("title", TgParser.nz(ch.title));
            cv.put("desc", TgParser.nz(ch.desc));
            cv.put("subs", TgParser.nz(ch.subs));
            cv.put("avatar", TgParser.nz(ch.avatar));
            cv.put("synced_at", System.currentTimeMillis());
            db.update("channels", cv, "user=?", new String[]{ch.user});
        } catch (Throwable ignored) {
        }
    }

    public Channel channelOf(String user) {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery(
                    "SELECT user,title,desc,subs,avatar FROM channels WHERE user=?", new String[]{user});
            if (c.moveToFirst()) {
                Channel ch = new Channel();
                ch.user = c.getString(0);
                ch.title = c.getString(1);
                ch.desc = c.getString(2);
                ch.subs = c.getString(3);
                ch.avatar = c.getString(4);
                return ch;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return null;
    }

    public boolean has(String user) {
        return channelOf(user) != null;
    }

    /** The built-in library talks to t.me directly, so it has nothing to relay. */
    @Override
    public String fetchTg(String path) {
        return null;
    }

    @Override
    public boolean remove(String user, String token) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete("messages", "channel=?", new String[]{user});
            db.delete("channels", "user=?", new String[]{user});
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
