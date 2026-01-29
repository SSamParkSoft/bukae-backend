
import sys
import os
import unittest
from unittest.mock import MagicMock

# Add src to path
sys.path.append(os.path.join(os.getcwd(), 'worker'))

from src.services.video_engine import VideoEngine
from src.dtos import TextOverlay, Transform, FontStyle, Stroke, Shadow

class TestSubtitleAlignment(unittest.TestCase):
    def test_vertical_alignment(self):
        engine = VideoEngine("/tmp", "test_task")
        
        # Mock FFmpeg stream
        mock_stream = MagicMock()
        
        # Helper to create text obj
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

        # 1. Test Bottom Alignment
        text_bottom = create_text("bottom")
        engine._apply_text_overlay(mock_stream, text_bottom)
        
        # Get arguments of the last call
        args = mock_stream.drawtext.call_args[1]
        y_expr = args['y']
        
        print(f"Bottom Align Y-Expr: {y_expr}")
        
        # Check if formula contains "raw_y + box_h - th" (approximately)
        # raw_y is 100, box_h is 100.
        # Expect: "100 + 100.0 - th + ..."
        self.assertIn("100 + 100.0 - th", y_expr)

        # 2. Test Top Alignment
        text_top = create_text("top")
        engine._apply_text_overlay(mock_stream, text_top)
        args = mock_stream.drawtext.call_args[1]
        y_expr = args['y']
        print(f"Top Align Y-Expr: {y_expr}")
        # Expect: "100 + ..." (no box_h addition)
        self.assertIn("100 + if", y_expr) # 100 + animation

        # 3. Test Center Alignment
        text_center = create_text("center")
        engine._apply_text_overlay(mock_stream, text_center)
        args = mock_stream.drawtext.call_args[1]
        y_expr = args['y']
        print(f"Center Align Y-Expr: {y_expr}")
        # Expect: "100 + (100.0 - th) / 2"
        self.assertIn("100 + (100.0 - th) / 2", y_expr)

if __name__ == '__main__':
    unittest.main()
