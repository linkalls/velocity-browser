"""Regression guards for Velocity Browser UI/UX fixes."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
JAVA = MAIN / "java/dev/velocity/chromium"
DRAWABLE = MAIN / "res/drawable"


class UiUxRegressionTest(unittest.TestCase):
    def setUp(self):
        self.activity = (JAVA / "ChromiumTestActivity.java").read_text()
        self.downloads = (JAVA / "CefriumDownloadController.java").read_text()
        self.pdf = (JAVA / "PdfPreviewActivity.java").read_text()

    def test_icon_buttons_use_centered_image_button_not_top_compound_drawable(self):
        self.assertIn("private ImageButton iconButton(", self.activity)
        self.assertNotIn("button.setCompoundDrawables(null, drawable, null, null)", self.activity)
        self.assertIn("ImageView.ScaleType.FIT_CENTER", self.activity)

    def test_menu_uses_semantically_correct_icons(self):
        for name in (
            "ic_browser_bookmark.xml",
            "ic_browser_book.xml",
            "ic_browser_reader.xml",
            "ic_browser_zoom.xml",
            "ic_browser_trash.xml",
        ):
            self.assertTrue((DRAWABLE / name).is_file(), f"Missing drawable {name}")
        start = self.activity.index("private void showMenu()")
        end = self.activity.index("private void menuSection(", start)
        menu = self.activity[start:end]
        self.assertIn("R.drawable.ic_browser_bookmark", menu)
        self.assertIn("R.drawable.ic_browser_book", menu)
        self.assertIn("R.drawable.ic_browser_copy, \"URLをコピー\"", menu)
        self.assertIn("R.drawable.ic_browser_zoom, \"表示倍率を変更\"", menu)
        self.assertNotIn("R.drawable.ic_browser_speed", menu)

    def test_history_clear_all_does_not_reuse_close_icon(self):
        start = self.activity.index("private void showHistory(String initialQuery)")
        end = self.activity.index("private void showCurrentSiteInfo()", start)
        history = self.activity[start:end]
        self.assertIn("R.drawable.ic_browser_trash", history)
        self.assertNotIn('iconButton(R.drawable.ic_browser_close, "すべて消去"', history)

    def test_settings_has_single_close_button_and_in_place_category_switch(self):
        start = self.activity.index("private void showSettingsCategory(String category)")
        end = self.activity.index("private String installedVersionLabel()", start)
        settings = self.activity[start:end]
        self.assertEqual(settings.count('"設定を閉じる"'), 1)
        self.assertNotIn("dialog[0].dismiss();\n                showSettingsCategory(name);", settings)

    def test_navigation_visual_disabled_states_and_light_surface_default(self):
        self.assertIn("back.setAlpha(canBack ? 1f : 0.35f)", self.activity)
        self.assertIn("forward.setAlpha(canForward ? 1f : 0.35f)", self.activity)
        self.assertIn("browser.setBackgroundColor(forceDark ? CANVAS : Color.WHITE)", self.activity)

    def test_download_dialogs_set_flag_secure_before_show(self):
        offer_start = self.downloads.index("private void offer(")
        offer_end = self.downloads.index("private void accept(", offer_start)
        offer = self.downloads[offer_start:offer_end]
        self.assertLess(offer.index("FLAG_SECURE"), offer.index("confirm.show();"))

        show_start = self.downloads.index("void show(boolean privateMode)")
        show_end = self.downloads.index("private void repaint()", show_start)
        show = self.downloads[show_start:show_end]
        self.assertLess(show.index("FLAG_SECURE"), show.index("listDialog.show();"))

    def test_user_facing_japanese_copy_is_consistently_polite(self):
        combined = self.activity + "\n" + self.downloads + "\n" + self.pdf
        for informal in ("できるよ", "してね", "したよ", "ないよ", "残るよ", "表示するよ"):
            self.assertNotIn(informal, combined, f"Informal copy remained: {informal}")


if __name__ == "__main__":
    unittest.main()
