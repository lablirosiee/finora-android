const functions = require("firebase-functions");
const nodemailer = require("nodemailer");
const cors = require("cors")({ origin: true });

const transporter = nodemailer.createTransport({
    service: "gmail",
    auth: {
        user: "yourgmail@gmail.com",
        pass: "tybv svqf pvhb eodp"
    }
});

exports.sendOtpEmail = functions.https.onRequest((req, res) => {

    cors(req, res, async () => {

        try {

            const email = req.body.email;
            const otp = req.body.otp;

            const mailOptions = {
                from: "Finora <yourgmail@gmail.com>",
                to: email,
                subject: "Finora Verification Code",
                html: `
                    <div style="font-family:sans-serif;padding:20px;">
                        <h2>Finora Email Verification</h2>
                        <p>Your OTP code is:</p>
                        <h1 style="letter-spacing:5px;">${otp}</h1>
                        <p>This code expires in 10 minutes.</p>
                    </div>
                `
            };

            await transporter.sendMail(mailOptions);

            res.status(200).send("OTP Sent");

        } catch (error) {

            console.error(error);

            res.status(500).send(error.toString());
        }
    });
});