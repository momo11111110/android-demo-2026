# 期中实验 NotePad 记事本应用 实验报告

## 一、实验目的

1. 掌握 **ContentProvider** 的数据共享机制，理解 `query / insert / update / delete` 四大操作与 `UriMatcher` 的 URI 匹配原理。
2. 掌握 **SQLiteOpenHelper** 的数据库建表、升级（`onUpgrade`）与字段扩展方法。
3. 掌握 **ListActivity + SimpleCursorAdapter** 的数据绑定方式，并能用 `ViewBinder` 对游标数据做自定义格式化。
4. 掌握 **选项菜单（OptionsMenu）/ 上下文菜单（ContextMenu）/ SearchView** 的综合运用。
5. 掌握 **Storage Access Framework**（`ACTION_CREATE_DOCUMENT`）的文件导出方式。
6. 理解 Android 15+ **edge-to-edge** 强制全屏布局带来的遮挡问题，并学会用 `WindowInsets` 适配。

## 二、实验环境

| 项目 | 说明 |
|------|------|
| 操作系统 | Windows 11 |
| 开发工具 | Android Studio |
| 编程语言 | Java |
| 构建工具 | Gradle（Kotlin DSL，AGP 9.3.3、Gradle 9.5） |
| 最低 SDK | 24（Android 7.0） |
| 目标 SDK | 37 |
| 数据存储 | SQLite + ContentProvider（`com.google.provider.NotePad`） |
| 测试设备 | OPPO Reno12 Pro 真机（Android 16，API 36） |

## 三、总体设计

应用基于经典 NotePad 示例的 **`ContentProvider + SQLite`** 架构移植并扩展，主要包含 4 个核心类：

| 类 | 职责 |
|----|------|
| `NotePad.java` | 契约类（Contract），定义 Authority、URI、列名常量（含新增的 `COLUMN_NAME_CATEGORY`） |
| `NotePadProvider.java` | 内容提供者，封装 SQLite 的增删改查；`DatabaseHelper.onUpgrade()` 用 `ALTER TABLE` 新增分类列 |
| `NotesList.java` | 笔记列表页（ListActivity），负责时间戳显示、搜索、分类筛选、排序、导出 |
| `NoteEditor.java` / `TitleEditor.java` | 笔记编辑页 / 标题编辑对话框 |

数据表 `notes` 主要字段：`_id`、`title`、`note`、`created_date`、`modified_date`、`category`（新增，0~4 表示分类）。

**统一查询入口**：列表页所有数据展示都汇聚到 `requery()` 方法，它把「搜索关键字 + 分类筛选 + 排序方式」三个条件动态拼接成一条 SQL 查询，保证各功能可以叠加使用。

<div align="center">

![笔记列表主页](screenshots/01_notes_list.jpg)

*图1　笔记列表主页（卡片式布局、分类色点、时间戳、内容摘要）*

</div>

## 四、基本要求实现

### 4.1 基本要求 1：列表显示笔记时间戳

**实现思路**：列表项布局 `noteslist_item.xml` 中新增一个 `TextView`（`R.id.note_modified`），绑定 `MODIFIED_DATE` 列。由于数据库存的是毫秒时间戳，需要通过 `SimpleCursorAdapter.ViewBinder` 在绑定时格式化为 `yyyy-MM-dd HH:mm`。

**核心代码**（`NotesList.java`）：

```java
final SimpleDateFormat dateFormat =
        new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
mAdapter.setViewBinder((view, cursor, columnIndex) -> {
    int id = view.getId();
    if (id == R.id.note_modified) {
        long time = cursor.getLong(columnIndex);
        ((TextView) view).setText(dateFormat.format(new Date(time)));
    } else if (id == R.id.note_preview) {
        // 内容摘要：去掉换行，作为一行预览
        String text = cursor.getString(columnIndex);
        text = TextUtils.isEmpty(text) ? "" : text.replace('\n', ' ').trim();
        ((TextView) view).setText(text);
    }
    // ... 其余分支见 5.2 分类色点
    return true;
});
```

**运行效果**：每条笔记卡片下方显示灰色时间戳，如 `2026-11-28 21:14`；标题下方同时显示正文摘要（见图1）。

### 4.2 基本要求 2：笔记查询

**实现思路**：在选项菜单中放入 `SearchView`（`android:actionViewClass`），监听 `OnQueryTextListener`，每输入一个字符就更新关键字并调用 `requery()`，实现**实时过滤**。查询条件为**标题或正文**的模糊匹配，使用参数化查询防止 SQL 注入。

**核心代码**：

```java
// 搜索框回调
@Override
public boolean onQueryTextChange(String newText) {
    mSearchKeyword = newText == null ? "" : newText.trim();
    requery();          // 输入即查询
    return true;
}

// requery() 中的查询条件拼接
if (!TextUtils.isEmpty(mSearchKeyword)) {
    selection.append("(")
            .append(NotePad.Notes.COLUMN_NAME_TITLE).append(" LIKE ? OR ")
            .append(NotePad.Notes.COLUMN_NAME_NOTE).append(" LIKE ?)");
    selectionArgs.add("%" + mSearchKeyword + "%");
    selectionArgs.add("%" + mSearchKeyword + "%");
}
```

<div align="center">

![搜索输入](screenshots/03_search_input.jpg)

*图2　点击放大镜展开搜索框，提示「输入标题或内容关键字」*

![搜索结果](screenshots/04_search_result.jpg)

*图3　输入「购物」后，列表实时过滤为唯一匹配的笔记*

</div>

## 五、扩展功能实现

本实验共实现 **4 项扩展功能**：界面美化、笔记分类（含筛选）、笔记排序、笔记导出。

### 5.1 扩展功能 1：界面美化

- **卡片式列表**：列表项根布局使用 `CardView` 风格的圆角背景 `note_item_bg.xml`（圆角 + 浅色描边 + 投影），条目之间留白，视觉层次更清晰。
- **统一主题色**：`themes.xml` 中将 `colorPrimary` 设为 teal 色系，标题栏、菜单强调色保持一致。
- **编辑页仿纸张**：`note_editor.xml` 背景为米色，`LinedEditText` 自绘淡色横线，模拟信纸书写体验。
- **空列表提示**：`noteslist.xml` 中配置 `@android:id/empty` 视图，无笔记时给出引导文案。

<div align="center">

![笔记编辑页](screenshots/02_editor.jpg)

*图4　编辑页：标题栏显示「编辑：笔记标题」，正文为米色横线纸张背景*

</div>

### 5.2 扩展功能 2：笔记分类与分类筛选

**实现思路**：

1. 数据表新增 `category` 整型列（0 默认 / 1 工作 / 2 学习 / 3 生活 / 4 重要）。数据库版本号 +1，在 `onUpgrade()` 中用 `ALTER TABLE notes ADD COLUMN category INTEGER DEFAULT 0` 就地升级，**保留旧数据**。
2. 列表项左侧圆点（`R.id.note_dot`）按分类着色，在 `ViewBinder` 中设置。
3. 长按笔记 →「设置分类」弹出单选对话框修改分类；选项菜单「分类查看」弹出筛选对话框，按分类过滤列表。

**核心代码**：

```java
private static final int[] CATEGORY_COLORS = {
        Color.GRAY, Color.RED, Color.BLUE, Color.GREEN, Color.rgb(255, 140, 0)
};

// ViewBinder 中给圆点着色
} else if (id == R.id.note_dot) {
    int category = cursor.getInt(columnIndex);
    if (category < 0 || category >= CATEGORY_COLORS.length) category = 0;
    // 必须 mutate()，否则多个列表项共享同一 Drawable，颜色会被互相覆盖
    Drawable dot = view.getBackground().mutate();
    dot.setTint(CATEGORY_COLORS[category]);
    view.setBackground(dot);
}

// requery() 中的分类筛选条件
if (mCategoryFilter != CATEGORY_ALL) {
    if (selection.length() > 0) selection.append(" AND ");
    selection.append(NotePad.Notes.COLUMN_NAME_CATEGORY).append(" = ?");
    selectionArgs.add(String.valueOf(mCategoryFilter));
}
```

<div align="center">

![分类查看对话框](screenshots/09_category_dialog.jpg)

*图5　「分类查看」对话框，可选择全部分类或某一分类*

![分类筛选结果](screenshots/10_category_filtered.jpg)

*图6　选择「学习」后，列表只保留学习分类的笔记（蓝色圆点）*

</div>

### 5.3 扩展功能 3：笔记排序

**实现思路**：选项菜单中加入「排序」子菜单，提供**按修改时间 / 按创建时间 / 按标题**三种方式。选择后只修改成员变量 `mSortOrder`，再调用 `requery()`，把排序字段直接交给 `ContentResolver.query()` 的第 4 个参数，无需在内存中排序。

**核心代码**：

```java
private String mSortOrder = NotePad.Notes.DEFAULT_SORT_ORDER;   // 默认修改时间倒序

// 菜单选择
else if (id == R.id.menu_sort_modified) {
    mSortOrder = NotePad.Notes.COLUMN_NAME_MODIFIED_DATE + " DESC";
    requery();
} else if (id == R.id.menu_sort_created) {
    mSortOrder = NotePad.Notes.COLUMN_NAME_CREATE_DATE + " DESC";
    requery();
} else if (id == R.id.menu_sort_title) {
    mSortOrder = NotePad.Notes.COLUMN_NAME_TITLE + " ASC";
    requery();
}

// query() 直接使用 mSortOrder
Cursor cursor = getContentResolver().query(
        getIntent().getData(), PROJECTION,
        selection.length() > 0 ? selection.toString() : null,
        selectionArgs.toArray(new String[0]),
        mSortOrder);
```

<div align="center">

![排序子菜单](screenshots/05_sort_menu.jpg)

*图7　排序子菜单提供三种排序方式*

![按标题排序](screenshots/06_sort_title.jpg)

*图8　按标题排序结果（Unicode 升序：英文标题在前）*

</div>

按修改时间、按创建时间排序的效果分别见图9、图10：

<div align="center">

![按修改时间排序](screenshots/07_sort_modified.jpg)

*图9　按修改时间倒序*

![按创建时间排序](screenshots/08_sort_created.jpg)

*图10　按创建时间倒序*

</div>

### 5.4 扩展功能 4：导出笔记为文本文件

**实现思路**：长按菜单新增「导出笔记」，使用 **Storage Access Framework** 的 `ACTION_CREATE_DOCUMENT` 调起系统文件选择器，把笔记标题作为默认文件名（过滤非法字符），用户选定位置后在 `onActivityResult()` 中通过 `ContentResolver.openOutputStream()` 写入 UTF-8 文本。该方式**无需申请存储权限**，兼容 Android 10+ 的分区存储。

**核心代码**：

```java
// 1. 构造默认文件名并调起系统保存框
String fileName = title.replaceAll("[\\\\/:*?\"<>|]", "_") + ".txt";
Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("text/plain");
intent.putExtra(Intent.EXTRA_TITLE, fileName);
startActivityForResult(intent, REQUEST_CODE_EXPORT);

// 2. 用户确认后写入内容（标题 + 空行 + 正文）
OutputStream os = getContentResolver().openOutputStream(destUri);
Writer writer = new OutputStreamWriter(os, StandardCharsets.UTF_8);
writer.write(title);
writer.write("\n\n");
writer.write(note);
writer.flush();
writer.close();
```

<div align="center">

![长按上下文菜单](screenshots/12_context_menu.jpg)

*图11　长按笔记弹出菜单：打开 / 复制 / 设置分类 / 导出笔记 / 删除 / 编辑标题*

![导出保存位置](screenshots/11_export_location.jpg)

*图12　调起系统文件选择器，用户可自由选择保存位置，导出成功后有 Toast 提示*

</div>

导出的 `期中实验计划.txt` 内容示例：

```
期中实验计划

完成时间戳显示和笔记查询功能，然后实现分类、排序和导出等附加功能。
```

## 六、开发中遇到的问题与解决

| 问题 | 原因分析 | 解决方法 |
|------|----------|----------|
| 列表页一启动就崩溃 | `SimpleCursorAdapter` 只赋给了局部变量，成员变量 `mAdapter` 一直为 null，`requery()` 中调用 `mAdapter.changeCursor()` 空指针 | 改为直接给成员变量 `mAdapter` 赋值 |
| 所有分类圆点变成同一颜色 | 多个列表项共享同一个 `Drawable` 实例，直接 `setTint` 会互相覆盖 | 着色前先调用 `drawable.mutate()` |
| 列表第一条被标题栏裁掉、编辑页正文"看不见" | Android 15+ 强制 edge-to-edge，内容铺满全屏被 ActionBar 遮挡；且 `setDecorFitsSystemWindows(true)` 在 targetSdk 37 下被忽略 | 给列表和编辑器设置 `OnApplyWindowInsetsListener`，按系统返回的 inset 补内边距 |
| 数据库升级后旧数据丢失 | `onUpgrade()` 直接 `DROP TABLE` 重建 | 改为 `ALTER TABLE ADD COLUMN` 就地新增列 |

## 七、运行方法

1. 用 Android Studio 打开本目录，等待 Gradle 同步完成。
2. 连接真机（开启 USB 调试）或启动模拟器，点击 **Run**。
3. 首次进入为空列表，点右上角「新建」图标即可创建笔记。
4. 常用操作：点条目编辑、长按弹出菜单、放大镜搜索、⋮ 菜单排序与分类筛选。

## 八、实验总结

本次实验在经典 NotePad 的 `ContentProvider + SQLite` 架构之上，完成了**时间戳显示**与**笔记查询**两项基本要求，并扩展了**界面美化、笔记分类与筛选、笔记排序、笔记导出**四项功能。

最大的收获是理解了「**单一查询入口**」的设计价值：搜索、分类、排序看似独立，实际上都可以归结为 `query()` 的 `selection / selectionArgs / sortOrder` 三个参数的组合，把它们统一收敛到 `requery()` 中，不仅代码简洁，还天然支持多条件叠加。此外，通过真机调试深入体会到了新版本 Android 的 edge-to-edge 行为差异，以及 `Drawable` 资源共享、`onUpgrade` 数据迁移等容易忽略的细节。
