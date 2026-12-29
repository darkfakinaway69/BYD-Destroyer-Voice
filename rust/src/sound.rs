//! Simple changes to finished sound: plain samples, -1..1.

/// How loud speech should be. Between Google's voices (about 0.11) and the loudest GLaDOS one (0.3).
pub const LOUD: f32 = 0.18;
const CEILING: f32 = 0.96;
/// Seconds of quiet left at each end of a sentence.
const KEEP: f32 = 0.05;

fn rms(x: &[f32]) -> f32 {
    if x.is_empty() { return 0.0 }
    let e: f64 = x.iter().map(|v| (v * v) as f64).sum();
    (e / x.len() as f64).sqrt() as f32
}

/// The loudness of the speech itself: silence between words doesn't count.
pub fn loudness(x: &[f32], rate: u32) -> f32 {
    let n = (rate / 50).max(1) as usize;
    if x.len() < n { return rms(x) }
    let parts: Vec<f32> = x.chunks_exact(n).map(rms).collect();
    let floor = parts.iter().fold(0f32, |a, b| a.max(*b)) * 0.15;
    let (mut sum, mut said) = (0f64, 0);
    for v in parts.iter().filter(|v| **v > floor) { sum += (v * v) as f64; said += 1 }
    if said == 0 { 0.0 } else { (sum / said as f64).sqrt() as f32 }
}

/// Brings every sentence to the same loudness; peaks that would be too loud are rounded off, never cut.
pub fn even(x: &mut [f32], rate: u32) {
    let now = loudness(x, rate);
    if now < 0.003 { return }
    let gain = (LOUD / now).clamp(0.3, 4.0);
    for v in x { *v = soft(*v * gain) }
}

fn soft(v: f32) -> f32 {
    let a = v.abs();
    if a <= 0.75 { return v }
    (0.75 + (CEILING - 0.75) * (1.0 - (-(a - 0.75) / (CEILING - 0.75)).exp())).copysign(v)
}

/// Leaves a little quiet at each end, with a short fade, so sentences follow each other evenly and nothing clicks.
pub fn trim(mut x: Vec<f32>, rate: u32) -> Vec<f32> {
    let quiet = (x.iter().fold(0f32, |a, b| a.max(b.abs())) * 0.02).max(0.004);
    let Some(first) = x.iter().position(|v| v.abs() > quiet) else { return Vec::new() };
    let last = x.iter().rposition(|v| v.abs() > quiet).unwrap_or(first);
    let pad = (KEEP * rate as f32) as usize;
    x.truncate((last + 1 + pad).min(x.len()));
    x.drain(..first.saturating_sub(pad));
    let n = x.len();
    let fade = (rate as usize / 200).min(n / 2);
    for i in 0..fade { let g = i as f32 / fade as f32; x[i] *= g; x[n - 1 - i] *= g }
    x
}

/// Played `factor` times faster (higher and shorter): with the voice made that much slower first, only the pitch changes.
pub fn faster(x: Vec<f32>, factor: f32) -> Vec<f32> {
    if (factor - 1.0).abs() < 0.005 || x.len() < 4 { return x }
    let end = x.len() - 1;
    (0..(x.len() as f32 / factor) as usize).map(|k| {
        let p = k as f32 * factor;
        let i = p as usize;
        let f = p - i as f32;
        let (a, b, c, d) = (x[i.saturating_sub(1).min(end)], x[i.min(end)], x[(i + 1).min(end)], x[(i + 2).min(end)]);
        b + 0.5 * f * (c - a + f * (2.0 * a - 5.0 * b + 4.0 * c - d + f * (3.0 * (b - c) + d - a)))
    }).collect()
}

/// 16-bit sound, as Android wants it.
pub fn pcm(x: &[f32]) -> Vec<u8> { x.iter().flat_map(|v| ((v.clamp(-1.0, 1.0) * 32767.0) as i16).to_le_bytes()).collect() }

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(v: f32) -> Vec<f32> { (0..22050).map(|i| if i % 8000 < 5000 { v * (2.0 * std::f32::consts::PI * 200.0 * i as f32 / 22050.0).sin() } else { 0.0 }).collect() }

    #[test] fn quiet_and_loud_sentences_come_out_the_same() {
        for v in [0.12, 0.6] { let mut x = tone(v); even(&mut x, 22050); assert!((loudness(&x, 22050) - LOUD).abs() < 0.01) }
        let mut x = tone(0.02);
        x[50] = 1.0;
        even(&mut x, 22050);
        assert!(x.iter().all(|v| v.abs() < 0.97));
        assert!(soft(-3.0) < -0.9 && soft(-3.0) >= -CEILING);
    }

    #[test] fn trim_and_pitch() {
        let mut x = vec![0f32; 22050];
        x[8000..12000].fill(0.5);
        assert_eq!(4000 + 2 * 1102, trim(x, 22050).len());
        assert!(trim(vec![0.0; 500], 22050).is_empty() && trim(vec![], 22050).is_empty());
        let y = faster(vec![0.3; 22000], 1.1);
        assert_eq!(20000, y.len());
        assert!((y[777] - 0.3).abs() < 0.001);
    }

    #[test] fn samples_for_android() { assert_eq!(vec![0, 0, 255, 127, 1, 128], pcm(&[0.0, 7.0, -1.0])) }
}
