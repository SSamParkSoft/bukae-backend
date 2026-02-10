def generate_spin_transition(stream1, stream2, duration=1.0, offset=5.0):
    """
    Generates a filter graph for a 'Spin' transition.
    
    Logic:
    1. Overlay steam2 ON TOP of stream1.
    2. During the transition window:
       - Stream A (outgoing): Rotate from 0 to -360, Fade Out.
       - Stream B (incoming): Rotate from 360 to 0, Fade In.
       
    Actually, simpler approach typically used:
    - Keep Stream B static (or simple fade in).
    - Rotate Stream A out? 
    
    Frontend Logic matching:
    - Rotate: -360 to 0. (Incoming sprite spins IN).
    - Previous sprite: just alpha fade out.
    """
    
    # This is pseudo-code for the filter string, as ffmpeg-python doesn't easily support arbitrary complex graph construction without `FilterNode` chaining.
    # Below is the raw complex filter string logic we would generate.
    
    """
    Inputs: [0:v] (Stream A), [1:v] (Stream B)
    Offset: 5.0s (Transition starts at 5s)
    Duration: 1.0s
    
    Filters:
    1. Prepare Stream B (Incoming):
       - Cut to start at offset.
       - Apply rotation: 'if(between(t,0,1), -2*PI*(1-t), 0)' (Spinning in)
       - Apply fade in: 'if(between(t,0,1), t, 1)'
    
    2. Overlay:
       - Overlay modified Stream B onto Stream A at timestamp 5.0s
    """
    
    print(f"--- Generating Spin Transition (Duration: {duration}s, Offset: {offset}s) ---")
    
    # FFmpeg Filter Expression for Rotation (Spin In from -360 to 0)
    # angle = -2*PI * (1 - progress)
    # progress = (t - start_time) / duration
    
    cmd = (
        f"ffmpeg -i input1.mp4 -i input2.mp4 -filter_complex \""
        f"[1:v]format=rgba,rotate=angle='-2*PI*(1-((t)/{duration}))':c=none:ow='rotw(2*PI/4)':oh='roth(2*PI/4)'[spinning_in];"
        f"[0:v][spinning_in]overlay=x=0:y=0:enable='between(t,{offset},{offset+duration})':eof_action=pass[outv]"
        f"\" -map \"[outv]\" output.mp4"
    )
    
    print(f"Command Concept:\n{cmd}")
    return cmd

if __name__ == "__main__":
    generate_spin_transition("clipA", "clipB")
