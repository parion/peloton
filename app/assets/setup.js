/* First-time setup. Riders listed here are created the first time the app opens; after that, riders are
   managed on the bike. photo is the name of a picture in this folder, or "" for initials.
   computer is the one that runs ROUVY: its Sunshine name and unique id ("" = just open Moonlight). */
window.SETUP = {
  riders: [{name: "Griffin", photo: ""}, {name: "Felina", photo: ""}],                       // e.g. [{name: "Alex", photo: "alex.jpg"}, {name: "Sam", photo: ""}]
  computer: {name: "", uuid: ""}
};
