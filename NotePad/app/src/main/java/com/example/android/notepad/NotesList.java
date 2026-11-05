/*
 * Copyright (C) 2007 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.example.android.notepad;

import com.example.android.notepad.NotePad;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ListActivity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ContextMenu.ContextMenuInfo;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.SearchView;
import android.widget.SimpleCursorAdapter;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * Displays a list of notes. Will display notes from the {@link Uri}
 * provided in the incoming Intent if there is one, otherwise it defaults to displaying the
 * contents of the {@link NotePadProvider}.
 *
 * 期中实验扩展：
 * 1. 基本要求1 —— 列表条目显示修改时间戳；
 * 2. 基本要求2 —— 根据标题或内容查询笔记（SearchView 关键字过滤）；
 * 3. 附加功能 —— UI 美化（卡片式列表条目）、笔记排序、笔记分类（颜色标记 + 分类筛选）、
 *    导出笔记（保存为 txt 文件）。
 */
public class NotesList extends ListActivity implements SearchView.OnQueryTextListener {

    // For logging and debugging
    private static final String TAG = "NotesList";

    /**
     * The columns needed by the cursor adapter
     */
    private static final String[] PROJECTION = new String[] {
            NotePad.Notes._ID,                              // 0
            NotePad.Notes.COLUMN_NAME_TITLE,                // 1
            NotePad.Notes.COLUMN_NAME_MODIFICATION_DATE,    // 2 时间戳
            NotePad.Notes.COLUMN_NAME_NOTE,                 // 3 内容预览
            NotePad.Notes.COLUMN_NAME_CATEGORY,             // 4 分类
    };

    /** The index of the title column */
    private static final int COLUMN_INDEX_TITLE = 1;

    /** 导出笔记请求码 */
    private static final int REQUEST_CODE_EXPORT = 100;

    /** 分类常量：-1 表示“全部”，0~4 与数据库 category 字段对应 */
    private static final int CATEGORY_ALL = -1;

    /** 各分类对应的颜色（与 colors.xml 中 category_0 ~ category_4 一致） */
    private static final int[] CATEGORY_COLORS = {
            0xFF90A4AE, // 0 默认 灰
            0xFFEF5350, // 1 工作 红
            0xFF42A5F5, // 2 学习 蓝
            0xFF66BB6A, // 3 生活 绿
            0xFFFFA726, // 4 重要 橙
    };

    /**
     * onCreate is called when Android starts this Activity from scratch.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // The user does not need to hold down the key to use menu shortcuts.
        setDefaultKeyMode(DEFAULT_KEYS_SHORTCUT);

        // UI 美化：使用自定义列表布局（卡片列表 + 空提示）
        setContentView(R.layout.noteslist);

        /*
         * Android 15+ 强制 edge-to-edge（targetSdk 37 无法关闭），
         * 列表会铺满全屏并被标题栏遮挡。系统给出的顶部 inset 已包含标题栏区域，
         * 这里直接按 inset 补内边距，保证第一条笔记完整显示在标题栏下方。
         */
        final ListView listView = getListView();
        final int padTop = listView.getPaddingTop();
        final int padBottom = listView.getPaddingBottom();
        listView.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(
                    v.getPaddingLeft(),
                    padTop + insets.getSystemWindowInsetTop(),
                    v.getPaddingRight(),
                    padBottom + insets.getSystemWindowInsetBottom());
            return insets;
        });

        /* If no data is given in the Intent that started this Activity, then this Activity
         * was started when the intent filter matched a MAIN action. We should use the default
         * provider URI.
         */
        // Gets the intent that started this Activity.
        Intent intent = getIntent();

        // If there is no data associated with the Intent, sets the data to the default URI, which
        // accesses a list of notes.
        if (intent.getData() == null) {
            intent.setData(NotePad.Notes.CONTENT_URI);
        }

        /*
         * Sets the callback for context menu activation for the ListView. The listener is set
         * to be this Activity. The effect is that context menus are enabled for items in the
         * ListView, and the context menu is handled by a method in NotesList.
         */
        getListView().setOnCreateContextMenuListener(this);

        /*
         * The following two arrays create a "map" between columns in the cursor and view IDs
         * for items in the ListView. Each element in the dataColumns array represents
         * a column name; each element in the viewID array represents the ID of a View.
         * The SimpleCursorAdapter maps them in ascending order to determine where each column
         * value will appear in the ListView.
         */

        // The names of the cursor columns to display in the view
        String[] dataColumns = {
                NotePad.Notes.COLUMN_NAME_TITLE,             // 标题
                NotePad.Notes.COLUMN_NAME_MODIFICATION_DATE, // 修改时间（时间戳显示）
                NotePad.Notes.COLUMN_NAME_NOTE,              // 内容预览
                NotePad.Notes.COLUMN_NAME_CATEGORY,          // 分类色标
        };

        // The view IDs that will display the cursor columns in noteslist_item.xml
        int[] viewIDs = {
                R.id.note_title,
                R.id.note_modified,
                R.id.note_preview,
                R.id.note_dot,
        };

        // Creates the backing adapter for the ListView.
        mAdapter = new SimpleCursorAdapter(
                      this,                             // The Context for the ListView
                      R.layout.noteslist_item,          // Points to the XML for a list item
                      null,                             // 游标由 requery() 提供
                      dataColumns,
                      viewIDs,
                      0
              );

        /*
         * 使用 ViewBinder 对各列数据做格式化：
         * - 修改时间列：格式化为 "yyyy-MM-dd HH:mm"（基本要求1：时间戳显示）
         * - 内容列：去掉换行作为摘要预览
         * - 分类列：给圆点设置分类颜色
         */
        final SimpleDateFormat dateFormat =
                new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        mAdapter.setViewBinder((view, cursor, columnIndex) -> {
            int id = view.getId();
            if (id == R.id.note_modified) {
                long time = cursor.getLong(columnIndex);
                ((TextView) view).setText(dateFormat.format(new Date(time)));
            } else if (id == R.id.note_preview) {
                String text = cursor.getString(columnIndex);
                text = TextUtils.isEmpty(text) ? "" : text.replace('\n', ' ').trim();
                ((TextView) view).setText(text);
            } else if (id == R.id.note_dot) {
                int category = cursor.getInt(columnIndex);
                if (category < 0 || category >= CATEGORY_COLORS.length) {
                    category = 0;
                }
                // 必须先 mutate()，否则多个列表项共享同一 Drawable，颜色会被覆盖
                Drawable dot = view.getBackground().mutate();
                dot.setTint(CATEGORY_COLORS[category]);
                view.setBackground(dot);
            } else if (id == R.id.note_title) {
                String text = cursor.getString(columnIndex);
                ((TextView) view).setText(TextUtils.isEmpty(text) ? "" : text);
            } else {
                return false;
            }
            return true;
        });

        // Sets the ListView's adapter to be the cursor adapter that was just created.
        setListAdapter(mAdapter);

        // 首次查询，显示全部笔记
        requery();
    }

    /**
     * 执行查询并刷新列表。
     * 组合三个过滤/排序条件：搜索关键字（基本要求2）、分类筛选（附加功能）、排序方式（附加功能）。
     */
    private void requery() {
        StringBuilder selection = new StringBuilder();
        ArrayList<String> selectionArgs = new ArrayList<String>();

        // 基本要求2：按标题或内容模糊查询
        if (!TextUtils.isEmpty(mSearchKeyword)) {
            selection.append("(")
                    .append(NotePad.Notes.COLUMN_NAME_TITLE).append(" LIKE ? OR ")
                    .append(NotePad.Notes.COLUMN_NAME_NOTE).append(" LIKE ?)");
            selectionArgs.add("%" + mSearchKeyword + "%");
            selectionArgs.add("%" + mSearchKeyword + "%");
        }

        // 附加功能：分类筛选
        if (mCategoryFilter != CATEGORY_ALL) {
            if (selection.length() > 0) {
                selection.append(" AND ");
            }
            selection.append(NotePad.Notes.COLUMN_NAME_CATEGORY).append(" = ?");
            selectionArgs.add(String.valueOf(mCategoryFilter));
        }

        Cursor cursor = getContentResolver().query(
                getIntent().getData(),                       // 数据 URI
                PROJECTION,                                  // 返回的列
                selection.length() > 0 ? selection.toString() : null, // 条件
                selectionArgs.toArray(new String[0]),        // 条件参数
                mSortOrder                                   // 排序方式
        );

        // 交给适配器刷新列表，旧游标由 changeCursor 关闭
        mCursor = cursor;
        mAdapter.changeCursor(cursor);
    }

    /**
     * Called when the user clicks the device's Menu button the first time for
     * this Activity.
     */
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate menu from XML resource
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.list_options_menu, menu);

        // 基本要求2：绑定搜索框，输入关键字即时过滤笔记
        MenuItem searchItem = menu.findItem(R.id.menu_search);
        SearchView searchView = (SearchView) searchItem.getActionView();
        if (searchView != null) {
            searchView.setQueryHint(getString(R.string.search_hint));
            searchView.setOnQueryTextListener(this);
        }

        // Generate any additional actions that can be performed on the
        // overall list.  In a normal install, there are no additional
        // actions found here, but this allows other applications to extend
        // our menu with their own actions.
        Intent intent = new Intent(null, getIntent().getData());
        intent.addCategory(Intent.CATEGORY_ALTERNATIVE);
        menu.addIntentOptions(Menu.CATEGORY_ALTERNATIVE, 0, 0,
                new ComponentName(this, NotesList.class), null, intent, 0, null);

        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        super.onPrepareOptionsMenu(menu);

        // The paste menu item is enabled if there is data on the clipboard.
        ClipboardManager clipboard = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);


        MenuItem mPasteItem = menu.findItem(R.id.menu_paste);

        // If the clipboard contains an item, enables the Paste option on the menu.
        if (clipboard.hasPrimaryClip()) {
            mPasteItem.setEnabled(true);
        } else {
            // If the clipboard is empty, disables the menu's Paste option.
            mPasteItem.setEnabled(false);
        }

        // Gets the number of notes currently being displayed.
        final boolean haveItems = getListAdapter().getCount() > 0;

        // If there are any notes in the list (which implies that one of
        // them is selected), then we need to generate the actions that
        // can be performed on the current selection.  This will be a combination
        // of our own specific actions along with any extensions that can be
        // found.
        if (haveItems) {

            // This is the selected item.
            Uri uri = ContentUris.withAppendedId(getIntent().getData(), getSelectedItemId());

            // Creates an array of Intents with one element. This will be used to send an Intent
            // based on the selected menu item.
            Intent[] specifics = new Intent[1];

            // Sets the Intent in the array to be an EDIT action on the URI of the selected note.
            specifics[0] = new Intent(Intent.ACTION_EDIT, uri);

            // Creates an array of menu items with one element. This will contain the EDIT option.
            MenuItem[] items = new MenuItem[1];

            // Creates an Intent with no specific action, using the URI of the selected note.
            Intent intent = new Intent(null, uri);

            /* Adds the category ALTERNATIVE to the Intent, with the note ID URI as its
             * data. This prepares the Intent as a place to group alternative options in the
             * menu.
             */
            intent.addCategory(Intent.CATEGORY_ALTERNATIVE);

            /*
             * Add alternatives to the menu
             */
            menu.addIntentOptions(
                Menu.CATEGORY_ALTERNATIVE,  // Add the Intents as options in the alternatives group.
                Menu.NONE,                  // A unique item ID is not required.
                Menu.NONE,                  // The alternatives don't need to be in order.
                null,                       // The caller's name is not excluded from the group.
                specifics,                  // These specific options must appear first.
                intent,                     // These Intent objects map to the options in specifics.
                Menu.NONE,                  // No flags are required.
                items                       // The menu items generated from the specifics-to-
                                            // Intents mapping
            );
                // If the Edit menu item exists, adds shortcuts for it.
                if (items[0] != null) {

                    // Sets the Edit menu item shortcut to numeric "1", letter "e"
                    items[0].setShortcut('1', 'e');
                }
            } else {
                // If the list is empty, removes any existing alternative actions from the menu
                menu.removeGroup(Menu.CATEGORY_ALTERNATIVE);
            }

        // Displays the menu
        return true;
    }

    /**
     * This method is called when the user selects an option from the menu, but no item
     * in the list is selected.
     */
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_add) {
            /*
             * Launches a new Activity using an Intent. The intent filter for the Activity
             * has to have action ACTION_INSERT. No category is set, so DEFAULT is assumed.
             * In effect, this starts the NoteEditor Activity in NotePad.
             */
            startActivity(new Intent(Intent.ACTION_INSERT, getIntent().getData()));
            return true;
        } else if (id == R.id.menu_paste) {
            /*
             * Launches a new Activity using an Intent. The intent filter for the Activity
             * has to have action ACTION_PASTE. No category is set, so DEFAULT is assumed.
             * In effect, this starts the NoteEditor Activity in NotePad.
             */
            startActivity(new Intent(Intent.ACTION_PASTE, getIntent().getData()));
            return true;
        } else if (id == R.id.menu_category) {
            // 附加功能：分类筛选
            showCategoryFilterDialog();
            return true;
        } else if (id == R.id.sort_modified) {
            // 附加功能：按修改时间排序（降序，默认）
            mSortOrder = NotePad.Notes.DEFAULT_SORT_ORDER;
            requery();
            return true;
        } else if (id == R.id.sort_created) {
            // 附加功能：按创建时间排序（降序）
            mSortOrder = NotePad.Notes.COLUMN_NAME_CREATE_DATE + " DESC";
            requery();
            return true;
        } else if (id == R.id.sort_title) {
            // 附加功能：按标题排序（升序）
            mSortOrder = NotePad.Notes.COLUMN_NAME_TITLE + " ASC";
            requery();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * 基本要求2：SearchView 回调。输入或提交关键字后立即按标题/内容过滤笔记。
     */
    @Override
    public boolean onQueryTextSubmit(String query) {
        // 键盘“完成”时同样触发过滤
        mSearchKeyword = query == null ? "" : query;
        requery();
        return true;
    }

    @Override
    public boolean onQueryTextChange(String newText) {
        // 输入过程中实时过滤
        mSearchKeyword = newText == null ? "" : newText;
        requery();
        return true;
    }

    /**
     * 附加功能（笔记分类）：弹出分类筛选对话框，选择后按分类过滤列表。
     */
    private void showCategoryFilterDialog() {
        String[] names = getResources().getStringArray(R.array.category_filter_names);
        int checked = mCategoryFilter == CATEGORY_ALL ? 0 : mCategoryFilter + 1;
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_category)
                .setSingleChoiceItems(names, checked, (dialog, which) -> {
                    // which=0 表示“全部分类”，否则对应分类 0~4
                    mCategoryFilter = which == 0 ? CATEGORY_ALL : which - 1;
                    requery();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * This method is called when the user context-clicks a note in the list. NotesList registers
     * itself as the handler for context menus in its ListView (this is done in onCreate()).
     */
    @Override
    public void onCreateContextMenu(ContextMenu menu, View view, ContextMenuInfo menuInfo) {

        // The data from the menu item.
        AdapterView.AdapterContextMenuInfo info;

        // Tries to get the position of the item in the ListView that was long-pressed.
        try {
            // Casts the incoming data object into the type for AdapterView objects.
            info = (AdapterView.AdapterContextMenuInfo) menuInfo;
        } catch (ClassCastException e) {
            // If the menu object can't be cast, logs an error.
            Log.e(TAG, "bad menuInfo", e);
            return;
        }

        /*
         * Gets the data associated with the item at the selected position. getItem() returns
         * whatever the backing adapter of the ListView has associated with the item. In NotesList,
         * the adapter associated all of the data for a note with its list item. As a result,
         * getItem() returns that data as a Cursor.
         */
        Cursor cursor = (Cursor) getListAdapter().getItem(info.position);

        // If the cursor is empty, then for some reason the adapter can't get the data from the
        // provider, so returns null to the caller.
        if (cursor == null) {
            // For some reason the requested item isn't available, do nothing
            return;
        }

        // Inflate menu from XML resource
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.list_context_menu, menu);

        // Sets the menu header to be the title of the selected note.
        menu.setHeaderTitle(cursor.getString(COLUMN_INDEX_TITLE));

        // Append to the
        // menu items for any other activities that can do stuff with it
        // as well.  This does a query on the system for any activities that
        // implement the ALTERNATIVE_ACTION for our data, adding a menu item
        // for each one that is found.
        Intent intent = new Intent(null, Uri.withAppendedPath(getIntent().getData(),
                                        Integer.toString((int) info.id) ));
        intent.addCategory(Intent.CATEGORY_ALTERNATIVE);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        menu.addIntentOptions(Menu.CATEGORY_ALTERNATIVE, 0, 0,
                new ComponentName(this, NotesList.class), null, intent, 0, null);
    }

    /**
     * This method is called when the user selects an item from the context menu
     * (see onCreateContextMenu()).
     */
    @Override
    public boolean onContextItemSelected(MenuItem item) {
        // The data from the menu item.
        AdapterView.AdapterContextMenuInfo info;

        try {
            // Casts the data object in the item into the type for AdapterView objects.
            info = (AdapterView.AdapterContextMenuInfo) item.getMenuInfo();
        } catch (ClassCastException e) {

            // If the object can't be cast, logs an error
            Log.e(TAG, "bad menuInfo", e);

            // Triggers default processing of the menu item.
            return false;
        }
        // Appends the selected note's ID to the URI sent with the incoming Intent.
        Uri noteUri = ContentUris.withAppendedId(getIntent().getData(), info.id);

        /*
         * Gets the menu item's ID and compares it to known actions.
         */
        int id = item.getItemId();
        if (id == R.id.context_open) {
            // Launch activity to view/edit the currently selected item
            startActivity(new Intent(Intent.ACTION_EDIT, noteUri));
            return true;
        } else if (id == R.id.context_copy) { //BEGIN_INCLUDE(copy)
            // Gets a handle to the clipboard service.
            ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);

            // Copies the notes URI to the clipboard. In effect, this copies the note itself
            clipboard.setPrimaryClip(ClipData.newUri(   // new clipboard item holding a URI
                    getContentResolver(),               // resolver to retrieve URI info
                    "Note",                             // label for the clip
                    noteUri));                          // the URI

            // Returns to the caller and skips further processing.
            return true;
            //END_INCLUDE(copy)
        } else if (id == R.id.context_delete) {
            // Deletes the note from the provider by passing in a URI in note ID format.
            getContentResolver().delete(
                    noteUri,  // The URI of the provider
                    null,     // No where clause is needed, since only a single note ID is being
                    // passed in.
                    null      // No where clause is used, so no where arguments are needed.
            );

            // Returns to the caller and skips further processing.
            return true;
        } else if (id == R.id.context_set_category) {
            // 附加功能：设置笔记分类
            showSetCategoryDialog(noteUri);
            return true;
        } else if (id == R.id.context_export) {
            // 附加功能：导出笔记为 txt 文件（系统文件选择器）
            startExport(noteUri);
            return true;
        }
        return super.onContextItemSelected(item);
    }

    /**
     * 附加功能（笔记分类）：弹出单选对话框，为笔记设置分类（同时作为列表中的颜色标记）。
     */
    private void showSetCategoryDialog(final Uri noteUri) {
        String[] names = getResources().getStringArray(R.array.category_names);
        Cursor c = getContentResolver().query(noteUri,
                new String[] { NotePad.Notes.COLUMN_NAME_CATEGORY }, null, null, null);
        int current = 0;
        if (c != null) {
            if (c.moveToFirst()) {
                current = c.getInt(0);
                if (current < 0 || current >= CATEGORY_COLORS.length) {
                    current = 0;
                }
            }
            c.close();
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_set_category)
                .setSingleChoiceItems(names, current, (dialog, which) -> {
                    ContentValues values = new ContentValues();
                    values.put(NotePad.Notes.COLUMN_NAME_CATEGORY, which);
                    getContentResolver().update(noteUri, values, null, null);
                    requery();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * 附加功能（导出笔记）：通过系统“创建文档”选择器将笔记保存为 txt 文件。
     */
    private void startExport(Uri noteUri) {
        Cursor c = getContentResolver().query(noteUri,
                new String[] { NotePad.Notes.COLUMN_NAME_TITLE }, null, null, null);
        String fileName = "note.txt";
        if (c != null) {
            if (c.moveToFirst()) {
                String title = c.getString(0);
                if (!TextUtils.isEmpty(title)) {
                    // 去除文件名中的非法字符
                    fileName = title.replaceAll("[\\\\/:*?\"<>|]", "_") + ".txt";
                }
            }
            c.close();
        }

        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, fileName);

        mExportNoteUri = noteUri;
        startActivityForResult(intent, REQUEST_CODE_EXPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_EXPORT && resultCode == Activity.RESULT_OK
                && data != null && data.getData() != null && mExportNoteUri != null) {
            exportNote(mExportNoteUri, data.getData());
        }
    }

    /**
     * 将笔记标题与内容写入用户选择的文件。
     */
    private void exportNote(Uri noteUri, Uri destUri) {
        Cursor c = getContentResolver().query(noteUri,
                new String[] {
                        NotePad.Notes.COLUMN_NAME_TITLE, // 0
                        NotePad.Notes.COLUMN_NAME_NOTE,  // 1
                }, null, null, null);
        if (c == null) {
            Toast.makeText(this, R.string.export_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        boolean success = false;
        try {
            if (c.moveToFirst()) {
                String title = c.getString(0);
                String note = c.getString(1);
                OutputStream os = getContentResolver().openOutputStream(destUri);
                if (os != null) {
                    Writer writer = new OutputStreamWriter(os, StandardCharsets.UTF_8);
                    writer.write(TextUtils.isEmpty(title) ? "" : title);
                    writer.write("\n\n");
                    writer.write(TextUtils.isEmpty(note) ? "" : note);
                    writer.flush();
                    writer.close();
                    success = true;
                }
            }
        } catch (IOException | SecurityException e) {
            Log.e(TAG, "export note failed", e);
            success = false;
        } finally {
            c.close();
        }
        Toast.makeText(this, success ? R.string.export_success : R.string.export_failed,
                Toast.LENGTH_SHORT).show();
    }

    /**
     * This method is called when the user clicks a note in the displayed list.
     *
     * This method handles incoming actions of either PICK (get data from the provider) or
     * GET_CONTENT (get or create data). If the incoming action is EDIT, this method sends a
     * new Intent to start NoteEditor.
     * @param l The ListView that contains the clicked item
     * @param v The View of the individual item
     * @param position The position of v in the displayed list
     * @param id The row ID of the clicked item
     */
    @Override
    protected void onListItemClick(ListView l, View v, int position, long id) {

        // Constructs a new URI from the incoming URI and the row ID
        Uri uri = ContentUris.withAppendedId(getIntent().getData(), id);

        // Gets the action from the incoming Intent
        String action = getIntent().getAction();

        // Handles requests for note data
        if (Intent.ACTION_PICK.equals(action) || Intent.ACTION_GET_CONTENT.equals(action)) {

            // Sets the result to return to the component that called this Activity. The
            // result contains the new URI
            setResult(RESULT_OK, new Intent().setData(uri));
        } else {

            // Sends out an Intent to start an Activity that can handle ACTION_EDIT. The
            // Intent's data is the note ID URI. The effect is to call NoteEdit.
            startActivity(new Intent(Intent.ACTION_EDIT, uri));
        }
    }

    /** The cursor adapter used by the ListView */
    private SimpleCursorAdapter mAdapter;

    /** 当前查询游标 */
    private Cursor mCursor;

    /** 搜索关键字（基本要求2） */
    private String mSearchKeyword = "";

    /** 分类筛选（附加功能）：-1 表示全部 */
    private int mCategoryFilter = CATEGORY_ALL;

    /** 当前排序方式（附加功能），默认按修改时间降序 */
    private String mSortOrder = NotePad.Notes.DEFAULT_SORT_ORDER;

    /** 正在导出的笔记 URI（附加功能：导出笔记） */
    private Uri mExportNoteUri;
}
