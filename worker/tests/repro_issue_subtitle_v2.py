
import sys
import os
import unittest
from unittest.mock import MagicMock

# Add src to path
sys.path.append(os.path.join(os.getcwd(), 'worker'))

# Fix: src.services requires src.dtos but relative import might fail if not careful
# We need to make sure 'src' is importable.
# The worker folder structure is worker/src/..., so adding worker/ to sys.path should work if run from root.

from src.services.video_engine import VideoEngine
from src.dtos import TextOverlay, Transform, FontStyle, Stroke, Shadow

class TestSubtitleAlignment(unittest.TestCase):
    def test_horizontal_alignment_logic(self):
        engine = VideoEngine("/tmp", "test_task")
        mock_stream = MagicMock()
        
        def create_text(alignment):
            return TextOverlay(
                content="Test",
                font=FontStyle(),
                stroke=Stroke(),
                shadow=Shadow(),
                alignment=alignment,
                transform=Transform(
                    x=100, y=100, width=200, height=100, 
                    scaleX=1.0, scaleY=1.0, 
                    anchor={'x': 0, 'y': 0}
                )
            )
            
        # Case 1: "bottom" only -> Should be Horizontal Center + Vertical Bottom
        text = create_text("bottom")
        engine._apply_text_overlay(mock_stream, text)
        args = mock_stream.drawtext.call_args[1]
        
        # Verify X (Center logic)
        # Center X expr: "raw_x + (box_w - tw) / 2"
        # raw_x=100, box_w=200
        # Expected X substring: "100 + (200.0 - tw) / 2"
        self.assertIn("100 + (200.0 - tw) / 2", args['x'])
        
        # Verify Y (Bottom logic)
        # Bottom Y expr: "raw_y + box_h - th"
        # raw_y=100, box_h=100
        self.assertIn("100 + 100.0 - th", args['y'])

    def test_explicit_alignments(self):
        engine = VideoEngine("/tmp", "test_task")
        mock_stream = MagicMock()
        
        def create_text(alignment):
            return TextOverlay(
                content="Test",
                font=FontStyle(),
                stroke=Stroke(),
                shadow=Shadow(),
                alignment=alignment,
                transform=Transform(
                    x=100, y=100, width=200, height=100, 
                    scaleX=1.0, scaleY=1.0, 
                    anchor={'x': 0, 'y': 0}
                )
            )

        # Case 2: "top-right" -> Horizontal Right + Vertical Top
        text = create_text("top-right")
        engine._apply_text_overlay(mock_stream, text)
        args = mock_stream.drawtext.call_args[1]
        
        # Verify X (Right logic)
        # Right X expr: "raw_x + box_w - tw"
        self.assertIn("100 + 200.0 - tw", args['x'])
        
        # Verify Y (Top logic)
        # Top Y expr: "raw_y" (+ animation)
        self.assertIn("100 + if", args['y'])

if __name__ == '__main__':
    unittest.main()
